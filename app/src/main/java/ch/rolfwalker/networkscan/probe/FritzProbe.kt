package ch.rolfwalker.networkscan.probe

import android.content.Context
import android.content.SharedPreferences
import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Authenticator
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import ch.rolfwalker.networkscan.inventory.FritzData
import ch.rolfwalker.networkscan.inventory.FritzHost
import ch.rolfwalker.networkscan.inventory.Mesh
import ch.rolfwalker.networkscan.inventory.MeshLink
import ch.rolfwalker.networkscan.inventory.MeshNode
import ch.rolfwalker.networkscan.inventory.RouterInfo
import ch.rolfwalker.networkscan.inventory.wanMbit
import java.io.IOException
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager

/**
 * Reads the router over TR-064 (HTTPS, port 49443): device description, DeviceInfo, host list, mesh topology,
 * WAN and Wi-Fi info. Everything is read-only. The probe logs what answers and in which shape, so the real
 * app can be built on facts about this box and FRITZ!OS version.
 */
object FritzProbe {
    private const val TR_PORT = 49443
    private val SOAP = "text/xml; charset=\"utf-8\"".toMediaType()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun pins(ctx: Context): SharedPreferences = ctx.getSharedPreferences("pins", Context.MODE_PRIVATE)

    fun forgetPins(ctx: Context) = pins(ctx).edit().clear().apply()

    private fun client(net: Network?, trust: TofuTrust, auth: Authenticator?): OkHttpClient {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trust), SecureRandom()) }
        val b = OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trust)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
        if (net != null) {
            b.socketFactory(net.socketFactory)
            b.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = net.getAllByName(hostname).toList()
            })
        }
        if (auth != null) b.authenticator(auth)
        return b.build()
    }

    /** Returns the IPs the router lists as active. */
    suspend fun run(ctx: Context, net: Network?, host: String, user: String, pass: String, log: Log): Set<String> =
        withContext(Dispatchers.IO) {
            val active = mutableSetOf<String>()
            if (host.isBlank()) {
                log("Keine Router-Adresse (kein Gateway gefunden). Adresse oben eintragen.")
                return@withContext active
            }
            val base = "https://$host:$TR_PORT"
            val trust = TofuTrust(pins(ctx), "$host:$TR_PORT")

            // 1. device description (no login needed)
            val desc: XNode = try {
                XmlLite.parse(get(client(net, trust, null), "$base/tr64desc.xml"))
            } catch (e: Exception) {
                log("tr64desc.xml: FEHLER ${msg(e)}")
                log("→ Mögliche Ursachen: (1) Android 17 blockiert das lokale Netz ohne Berechtigung (TCP läuft dann in einen Timeout), (2) in der Fritz!Box ist «Zugriff für Anwendungen zulassen» (Heimnetz → Netzwerk → Netzwerkeinstellungen) aus.")
                return@withContext active
            }
            log("TLS-Zertifikat SHA-256 ${trust.fingerprint?.take(23)}… ${if (trust.pinnedNew) "(neu gemerkt)" else "(stimmt mit dem gemerkten überein)"}")
            val dev = desc.find("device")
            log("Gerät: ${dev?.text("friendlyName")} · Modell ${dev?.text("modelName")} ${dev?.text("modelNumber")}")
            val services = desc.all("service").associate { it.text("serviceType") to it.text("controlURL") }
            log("Dienste (${services.size}): " + services.keys.map { it.substringAfter("service:") }.sorted().joinToString(", "))

            if (user.isBlank() || pass.isBlank()) {
                log("Keine Anmeldedaten angegeben: nur die Gerätebeschreibung wurde gelesen.")
                return@withContext active
            }

            // 2. authenticated calls
            val c = client(net, trust, DigestAuthenticator(user, pass))
            fun call(short: String, action: String, args: Map<String, String> = emptyMap()): Map<String, String> {
                val type = "urn:dslforum-org:service:$short"
                val ctl = services[type] ?: throw IOException("Dienst $short wird nicht angeboten")
                return soap(c, base, ctl, type, action, args)
            }
            fun attempt(label: String, block: () -> Unit) {
                try { block() } catch (e: Exception) { log("$label: FEHLER ${msg(e)}") }
            }

            attempt("DeviceInfo.GetInfo") {
                val r = call("DeviceInfo:1", "GetInfo")
                log("DeviceInfo: ${r["NewModelName"]} · Firmware ${r["NewSoftwareVersion"]} · Laufzeit ${uptime(r["NewUpTime"])}")
            }
            attempt("Hosts.GetHostNumberOfEntries") {
                log("Hosts: ${call("Hosts:1", "GetHostNumberOfEntries")["NewHostNumberOfEntries"]} Einträge laut Router")
            }
            attempt("Hosts.HostListPath") {
                val path = call("Hosts:1", "X_AVM-DE_GetHostListPath")["NewX_AVM-DE_HostListPath"] ?: throw IOException("kein Pfad geliefert")
                log("Hostliste liegt unter ${path.substringBefore('?')} (Sitzungsteil nicht protokolliert)")
                val body = fetchPath(ctx, net, host, path, user, pass, log, "Hostliste") ?: return@attempt
                val items = XmlLite.parse(body).all("Item")
                log("Hostliste: ${items.size} Geräte, ${items.count { it.text("Active") == "1" }} aktiv")
                log("Felder pro Gerät: " + (items.firstOrNull()?.children?.joinToString(", ") { it.name } ?: "–"))
                if (items.isEmpty()) log("Rohdaten (Anfang): ${body.take(400)}")
                items.sortedBy { ipKey(it.text("IPAddress")) }.forEach { n ->
                    val ip = n.text("IPAddress")
                    val act = n.text("Active") == "1"
                    if (act && ip.isNotEmpty()) active += ip
                    val model = n.text("X_AVM-DE_Model").let { if (it.isBlank()) "" else " [$it]" }
                    log("  ${ip.padEnd(15)} ${n.text("MACAddress")} ${if (act) "aktiv  " else "inaktiv"} ${n.text("InterfaceType").padEnd(9)} ${n.text("X_AVM-DE_Speed").padStart(4)} Mbit  ${n.text("HostName")}$model")
                }
            }
            attempt("Hosts.MeshListPath") {
                val path = call("Hosts:1", "X_AVM-DE_GetMeshListPath")["NewX_AVM-DE_MeshListPath"]
                    ?: throw IOException("kein Pfad geliefert (Funktion von dieser FRITZ!OS-Version nicht angeboten?)")
                val body = fetchPath(ctx, net, host, path, user, pass, log, "Mesh-Liste") ?: return@attempt
                summarizeMesh(body, log)
            }
            attempt("WAN.GetExternalIPAddress") {
                val r = try { call("WANIPConnection:1", "GetExternalIPAddress") } catch (e: Exception) { call("WANPPPConnection:1", "GetExternalIPAddress") }
                log("Externe IPv4: ${classify(r["NewExternalIPAddress"])} (Wert nicht protokolliert)")
            }
            attempt("WANCommonInterfaceConfig") {
                val r = call("WANCommonInterfaceConfig:1", "GetCommonLinkProperties")
                val type = r["NewWANAccessType"].orEmpty()
                log("WAN: $type · ${r["NewPhysicalLinkStatus"]} · ↓ ${wanMbit(r["NewLayer1DownstreamMaxBitRate"]?.toLongOrNull(), type) ?: "?"} ↑ ${wanMbit(r["NewLayer1UpstreamMaxBitRate"]?.toLongOrNull(), type) ?: "?"} Mbit/s (roh ↓ ${r["NewLayer1DownstreamMaxBitRate"]} ↑ ${r["NewLayer1UpstreamMaxBitRate"]})")
            }
            for (i in 1..3) attempt("WLANConfiguration:$i") {
                val r = call("WLANConfiguration:$i", "GetInfo")
                val n = runCatching { call("WLANConfiguration:$i", "GetTotalAssociations")["NewTotalAssociations"] }.getOrNull()
                log("WLAN $i: SSID «${r["NewSSID"]}» · Kanal ${r["NewChannel"]} · ${r["NewStandard"]} · ${r["NewStatus"]} · Clients ${n ?: "?"}")
            }
            active
        }

    /**
     * Structured read for the inventory: host list, mesh topology and router info. Throws if the router is
     * unreachable or the login fails; parts that are missing on this FRITZ!OS version end up in [FritzData.notes].
     */
    suspend fun fetch(ctx: Context, net: Network?, host: String, user: String, pass: String): FritzData =
        withContext(Dispatchers.IO) {
            if (host.isBlank()) throw IOException("Keine Router-Adresse angegeben")
            if (user.isBlank() || pass.isBlank()) throw IOException("Fritz!Box-Benutzer und Passwort fehlen (Einstellungen)")
            val base = "https://$host:$TR_PORT"
            val trust = TofuTrust(pins(ctx), "$host:$TR_PORT")
            val desc = try { XmlLite.parse(get(client(net, trust, null), "$base/tr64desc.xml")) }
            catch (e: Exception) { throw IOException("Fritz!Box nicht erreichbar (${msg(e)})") }
            val services = desc.all("service").associate { it.text("serviceType") to it.text("controlURL") }
            val c = client(net, trust, DigestAuthenticator(user, pass))
            fun call(short: String, action: String): Map<String, String> {
                val type = "urn:dslforum-org:service:$short"
                val ctl = services[type] ?: throw IOException("Dienst $short wird nicht angeboten")
                return soap(c, base, ctl, type, action, emptyMap())
            }
            val notes = mutableListOf<String>()
            var model = ""; var fw = ""
            // the first authenticated call doubles as the login check, so its error is passed on
            call("DeviceInfo:1", "GetInfo").let { model = it["NewModelName"].orEmpty(); fw = it["NewSoftwareVersion"].orEmpty() }

            val hosts = try {
                val path = call("Hosts:1", "X_AVM-DE_GetHostListPath")["NewX_AVM-DE_HostListPath"] ?: throw IOException("kein Pfad")
                val body = fetchPath(ctx, net, host, path, user, pass, {}, "Hostliste") ?: throw IOException("Hostliste nicht ladbar")
                XmlLite.parse(body).all("Item").map { n ->
                    FritzHost(
                        ip = n.text("IPAddress"),
                        mac = n.text("MACAddress").lowercase(),
                        active = n.text("Active") == "1",
                        name = n.text("HostName"),
                        friendly = n.text("X_AVM-DE_FriendlyName"),
                        iface = n.text("InterfaceType"),
                        speed = n.text("X_AVM-DE_Speed").toIntOrNull(),
                        model = n.text("X_AVM-DE_Model"),
                        deviceClass = n.text("X_AVM-DE_DeviceClass"),
                        guest = n.text("X_AVM-DE_Guest") == "1",
                    )
                }
            } catch (e: Exception) { notes += "Hostliste: ${msg(e)}"; emptyList() }

            val mesh = try {
                val path = call("Hosts:1", "X_AVM-DE_GetMeshListPath")["NewX_AVM-DE_MeshListPath"] ?: throw IOException("kein Pfad")
                val body = fetchPath(ctx, net, host, path, user, pass, {}, "Mesh-Liste") ?: throw IOException("Mesh-Liste nicht ladbar")
                parseMesh(body)
            } catch (e: Exception) { notes += "Mesh: ${msg(e)}"; Mesh() }

            var wanType = ""; var down: Long? = null; var up: Long? = null
            try {
                val r = call("WANCommonInterfaceConfig:1", "GetCommonLinkProperties")
                wanType = r["NewWANAccessType"].orEmpty()
                down = r["NewLayer1DownstreamMaxBitRate"]?.toLongOrNull()
                up = r["NewLayer1UpstreamMaxBitRate"]?.toLongOrNull()
            } catch (e: Exception) { notes += "WAN: ${msg(e)}" }

            FritzData(hosts, mesh, RouterInfo(model, fw, wanType, down, up), notes)
        }

    /** An authenticated TR-064 connection for the live tools (called repeatedly, so the services are looked up once). */
    class Session internal constructor(private val c: OkHttpClient, private val base: String, private val services: Map<String, String>) {
        fun call(short: String, action: String): Map<String, String> {
            val type = "urn:dslforum-org:service:$short"
            val ctl = services[type] ?: throw IOException("Dienst $short wird nicht angeboten")
            return soap(c, base, ctl, type, action, emptyMap())
        }
    }

    suspend fun open(ctx: Context, net: Network?, host: String, user: String, pass: String): Session = withContext(Dispatchers.IO) {
        if (host.isBlank() || user.isBlank() || pass.isBlank()) throw IOException("Fritz!Box-Zugang fehlt (Einstellungen)")
        val base = "https://$host:$TR_PORT"
        val trust = TofuTrust(pins(ctx), "$host:$TR_PORT")
        val desc = try { XmlLite.parse(get(client(net, trust, null), "$base/tr64desc.xml")) }
        catch (e: Exception) { throw IOException("Fritz!Box nicht erreichbar (${msg(e)})") }
        Session(client(net, trust, DigestAuthenticator(user, pass)), base, desc.all("service").associate { it.text("serviceType") to it.text("controlURL") })
    }

    /** Schema 8.x: nodes[] with node_interfaces[] (mac_address) and node_links[] (node_1_uid, node_2_uid). */
    private fun parseMesh(body: String): Mesh {
        val root = json.parseToJsonElement(body).jsonObject
        val nodesJson = root["nodes"]?.jsonArray ?: return Mesh()
        val links = LinkedHashMap<String, MeshLink>()
        val nodes = nodesJson.map { n ->
            val o = n.jsonObject
            val ifs = o["node_interfaces"]?.jsonArray.orEmpty().map { it.jsonObject }
            val macs = (ifs.map { it.str("mac_address") } + o.str("device_mac_address"))
                .filter { it != "?" }.map { it.lowercase() }.distinct()
            ifs.forEach { i ->
                i["node_links"]?.jsonArray.orEmpty().forEach { l ->
                    val lo = l.jsonObject
                    val a = lo.str("node_1_uid"); val b = lo.str("node_2_uid")
                    if (a == "?" || b == "?") return@forEach
                    val key = listOf(a, b).sorted().joinToString("|") + lo.str("type")
                    links.putIfAbsent(key, MeshLink(a, b, lo.str("type"), lo.str("state"), lo.str("cur_data_rate_rx").toLongOrNull(), lo.str("cur_data_rate_tx").toLongOrNull()))
                }
            }
            MeshNode(o.str("uid"), o.str("device_name").takeIf { it != "?" }.orEmpty(), o.str("device_model").takeIf { it != "?" }.orEmpty(), o.str("mesh_role"), macs)
        }
        return Mesh(nodes, links.values.toList())
    }

    private fun get(c: OkHttpClient, url: String): String =
        c.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            it.body.string()
        }

    private fun soap(c: OkHttpClient, base: String, ctl: String, type: String, action: String, args: Map<String, String>): Map<String, String> {
        val argXml = args.entries.joinToString("") { "<${it.key}>${it.value.replace("&", "&amp;").replace("<", "&lt;")}</${it.key}>" }
        val body = "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"$type\">$argXml</u:$action></s:Body></s:Envelope>"
        val req = Request.Builder().url("$base$ctl").header("SoapAction", "$type#$action").post(body.toRequestBody(SOAP)).build()
        c.newCall(req).execute().use { r ->
            val text = r.body.string()
            if (r.code == 401) {
                throw IOException("HTTP 401 (${challenge(r.header("WWW-Authenticate"))}): Benutzer oder Passwort falsch, oder dem Benutzer fehlt das Recht «FRITZ!Box-Einstellungen»")
            }
            val doc = runCatching { XmlLite.parse(text) }.getOrNull()
            if (!r.isSuccessful) {
                val code = doc?.find("errorCode")?.text?.trim()
                val d = doc?.find("errorDescription")?.text?.trim()
                throw IOException("HTTP ${r.code}" + if (code != null) ", SOAP-Fehler $code $d" else "")
            }
            val resp = doc?.find("${action}Response") ?: throw IOException("Antwort ohne ${action}Response")
            return resp.children.associate { it.name to it.text.trim() }
        }
    }

    /** The list paths are served by the router itself; which port depends on the FRITZ!OS version, so try both. */
    private fun fetchPath(ctx: Context, net: Network?, host: String, path: String, user: String, pass: String, log: Log, label: String): String? {
        for (port in listOf(TR_PORT, 443)) {
            try {
                val t = TofuTrust(pins(ctx), "$host:$port")
                val body = get(client(net, t, DigestAuthenticator(user, pass)), "https://$host:$port$path")
                log("$label: von Port $port geladen (${body.length} Zeichen)")
                return body
            } catch (e: Exception) {
                log("$label über Port $port: ${msg(e)}")
            }
        }
        return null
    }

    private fun summarizeMesh(body: String, log: Log) {
        try {
            val root = json.parseToJsonElement(body).jsonObject
            log("Mesh: Schlüssel ${root.keys.joinToString()} · Schema ${root.str("schema_version")}")
            val nodes = root["nodes"]?.jsonArray ?: run { log("  kein «nodes»-Array"); return }
            log("Mesh: ${nodes.size} Knoten")
            nodes.forEach { n ->
                val o = n.jsonObject
                val ifs = o["node_interfaces"]?.jsonArray.orEmpty()
                val links = ifs.sumOf { it.jsonObject["node_links"]?.jsonArray?.size ?: 0 }
                log("  ${o.str("device_name")} [${o.str("device_model")}] Rolle ${o.str("mesh_role")} · ${ifs.size} Schnittstellen · $links Links")
            }
            nodes.flatMap { it.jsonObject["node_interfaces"]?.jsonArray.orEmpty() }
                .flatMap { it.jsonObject["node_links"]?.jsonArray.orEmpty() }
                .take(6)
                .forEach { l ->
                    val o = l.jsonObject
                    log("  Link-Beispiel: ${o.str("type")} ${o.str("state")} · rx ${o.str("cur_data_rate_rx")} / tx ${o.str("cur_data_rate_tx")} kbit/s · RSNI ${o.str("rx_rsni")}")
                }
        } catch (e: Exception) {
            log("Mesh-JSON nicht lesbar (${msg(e)}). Anfang: ${body.take(300)}")
        }
    }

    /** Scheme, realm, qop and algorithm of a WWW-Authenticate header (the nonce is left out). */
    private fun challenge(h: String?): String {
        if (h == null) return "kein WWW-Authenticate-Header"
        val p = Regex("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]*))").findAll(h).associate { it.groupValues[1].lowercase() to (it.groups[2]?.value ?: it.groupValues[3]) }
        return "${h.substringBefore(' ')} realm=${p["realm"]} qop=${p["qop"]} algorithm=${p["algorithm"] ?: "MD5"}"
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull ?: "?"

    private fun msg(e: Exception) = "${e.javaClass.simpleName}: ${e.message}".take(180)

    private fun uptime(s: String?): String {
        val sec = s?.toLongOrNull() ?: return "?"
        return "${sec / 86400} d ${sec % 86400 / 3600} h"
    }

    /** Public, CGNAT (100.64.0.0/10) or private – matters for remote access; the address itself is not logged. */
    private fun classify(ip: String?): String {
        if (ip.isNullOrBlank() || ip == "0.0.0.0") return "keine"
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return "unbekanntes Format"
        return when {
            p[0] == 100 && p[1] in 64..127 -> "CGNAT (100.64/10), von aussen nicht erreichbar"
            p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) -> "privat (Doppel-NAT?)"
            else -> "öffentlich"
        }
    }
}
