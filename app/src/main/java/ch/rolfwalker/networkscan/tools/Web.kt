package ch.rolfwalker.networkscan.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Shared OkHttp client and JSON helpers of the tools that talk to the internet. */
object Web {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
    }
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun getJson(url: String, accept: String = "application/json"): JsonObject = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("Accept", accept).header("User-Agent", "Netzwerkscan").build()).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}" + (if (r.code == 404) " (nicht gefunden)" else "") + " bei ${r.request.url.host}")
            json.parseToJsonElement(body) as? JsonObject ?: throw IOException("Unerwartete Antwort")
        }
    }
}

fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.arr(): JsonArray = this as? JsonArray ?: JsonArray(emptyList())

/** RDAP (the JSON successor of WHOIS) through the rdap.org redirector, which forwards to the responsible registry. */
object Rdap {
    class Result(val title: String, val rows: List<Pair<String, String>>)

    /** Registries missing from the IANA bootstrap list that rdap.org uses (it answers 404 for them). */
    private val TLD_SERVERS = mapOf(
        "ch" to "https://rdap.nic.ch/domain/", "li" to "https://rdap.nic.li/domain/",
        "de" to "https://rdap.denic.de/domain/", "io" to "https://rdap.identitydigital.services/rdap/domain/",
        "uk" to "https://rdap.nominet.uk/uk/domain/",
    )

    private val ipRx = Regex("^(\\d{1,3}(\\.\\d{1,3}){3}|[0-9a-fA-F:]+:[0-9a-fA-F:]*)$")

    fun clean(input: String): String =
        input.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore('?').trimEnd('.')

    suspend fun lookup(input: String): Result {
        val q = clean(input)
        if (q.isEmpty()) throw IOException("Bitte Domain oder IP eingeben")
        return if (ipRx.matches(q)) ip(q) else domain(q)
    }

    private fun date(s: String?): String {
        if (s == null) return "–"
        if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(s)) return s.split('-').reversed().joinToString(".")   // date-only, e.g. .ch registry
        val fmts = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (f in fmts) runCatching {
            val p = SimpleDateFormat(f, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!
            return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN).format(p)
        }
        return s.take(10)
    }

    private fun vcardName(e: JsonObject): String? =
        e["vcardArray"].arr().getOrNull(1).arr().firstOrNull { it.arr().firstOrNull().str() == "fn" }?.arr()?.getOrNull(3).str()

    private suspend fun domain(d: String): Result {
        val tld = d.substringAfterLast('.')
        val url = (TLD_SERVERS[tld] ?: "https://rdap.org/domain/") + d
        val o = try {
            Web.getJson(url, "application/rdap+json")
        } catch (e: IOException) {
            if (e.message?.startsWith("HTTP 404") == true)
                throw IOException("Keine Angaben gefunden. Entweder gibt es die Domain nicht, oder die Endung «.$tld» bietet keinen RDAP-Dienst an (z. B. .at, .uk, .nl).")
            throw e
        }
        val rows = mutableListOf<Pair<String, String>>()
        rows += "Domain" to (o["ldhName"].str() ?: d)
        val registrar = o["entities"].arr().mapNotNull { it.obj() }.firstOrNull { e -> e["roles"].arr().any { it.str() == "registrar" } }
        registrar?.let { vcardName(it) }?.let { rows += "Registrar" to it }
        o["status"].arr().mapNotNull { it.str() }.takeIf { it.isNotEmpty() }?.let { rows += "Status" to it.joinToString(", ") }
        o["events"].arr().mapNotNull { it.obj() }.forEach { e ->
            val label = when (e["eventAction"].str()) {
                "registration" -> "Registriert"; "expiration" -> "Läuft ab"; "last changed" -> "Zuletzt geändert"
                "last update of RDAP database" -> null; else -> null
            }
            if (label != null) rows += label to date(e["eventDate"].str())
        }
        o["nameservers"].arr().mapNotNull { it.obj()?.get("ldhName").str() }.takeIf { it.isNotEmpty() }?.let { rows += "Nameserver" to it.joinToString("\n") }
        o["secureDNS"].obj()?.get("delegationSigned")?.let { rows += "DNSSEC" to if (it.str() == "true") "signiert" else "nicht signiert" }
        return Result(d, rows)
    }

    private suspend fun ip(ip: String): Result {
        val o = Web.getJson("https://rdap.org/ip/$ip", "application/rdap+json")
        val rows = mutableListOf<Pair<String, String>>()
        o["name"].str()?.let { rows += "Netzname" to it }
        val start = o["startAddress"].str(); val end = o["endAddress"].str()
        if (start != null && end != null) rows += "Adressbereich" to "$start – $end"
        o["country"].str()?.let { rows += "Land" to (Geo.Place(it).let { p -> if (p.flag.isNotEmpty()) p.label else it }) }
        o["type"].str()?.let { rows += "Art" to it }
        o["entities"].arr().mapNotNull { it.obj() }.forEach { e ->
            val role = e["roles"].arr().mapNotNull { it.str() }.firstOrNull()
            vcardName(e)?.let { rows += (when (role) { "registrant" -> "Inhaber"; "abuse" -> "Abuse-Kontakt"; "technical" -> "Technik"; "administrative" -> "Verwaltung"; "registrar" -> "Registrar"; else -> role ?: "Kontakt" }) to it }
        }
        o["handle"].str()?.let { rows += "Kennung" to it }
        o["events"].arr().mapNotNull { it.obj() }.firstOrNull { it["eventAction"].str() == "last changed" }?.let { rows += "Zuletzt geändert" to date(it["eventDate"].str()) }
        return Result(ip, rows)
    }
}

/** Own public addresses (IPv4 and IPv6) and who operates them. ipify answers per address family; ipwho.is adds operator and country. */
object PublicIp {
    class Info(val ip4: String?, val ip6: String?, val code: String, val country: String, val region: String, val city: String, val isp: String, val org: String, val asn: String, val domain: String)

    private suspend fun family(url: String): String? =
        try { Web.getJson(url)["ip"].str()?.takeIf { it.isNotBlank() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    suspend fun lookup(): Info = coroutineScope {
        val v4 = async { family("https://api4.ipify.org?format=json") }
        val v6 = async { family("https://api6.ipify.org?format=json") }
        val ip4 = v4.await(); val ip6 = v6.await()
        val primary = ip4 ?: ip6 ?: throw IOException("Keine öffentliche Adresse ermittelt (keine Internetverbindung?)")
        val o = Web.getJson("https://ipwho.is/$primary")
        if (o["success"].str() == "false") throw IOException(o["message"].str() ?: "Dienst hat nicht geantwortet")
        val c = o["connection"].obj()
        Info(
            ip4 = ip4, ip6 = ip6, code = o["country_code"].str().orEmpty(),
            country = listOfNotNull(o["country"].str(), o["country_code"].str()?.let { "($it)" }).joinToString(" "),
            region = o["region"].str().orEmpty(), city = o["city"].str().orEmpty(),
            isp = c?.get("isp").str().orEmpty(), org = c?.get("org").str().orEmpty(),
            asn = c?.get("asn").str()?.let { "AS$it" }.orEmpty(), domain = c?.get("domain").str().orEmpty(),
        )
    }
}
