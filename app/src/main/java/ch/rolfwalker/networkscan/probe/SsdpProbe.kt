package ch.rolfwalker.networkscan.probe

import android.content.Context
import android.net.Network
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** SSDP M-SEARCH on the LAN, then the UPnP device descriptions (name, manufacturer, model) of whoever answered. */
object SsdpProbe {
    private data class Reply(val ip: String, val st: String, val server: String, val location: String)

    suspend fun run(ctx: Context, net: Network?, log: Log): Set<String> = withContext(Dispatchers.IO) {
        val wifi = ctx.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi.createMulticastLock("networkscan-ssdp").apply { setReferenceCounted(false); acquire() }
        val replies = mutableListOf<Reply>()
        try {
            MulticastSocket().use { sock ->
                net?.bindSocket(sock)
                sock.soTimeout = 400
                sock.timeToLive = 4
                val group = InetAddress.getByName("239.255.255.250")
                fun send(st: String) {
                    val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $st\r\n" +
                        "USER-AGENT: Android UPnP/1.1 Networkscan/0.1\r\n\r\n").toByteArray()
                    sock.send(DatagramPacket(msg, msg.size, group, 1900))
                }
                try { send("ssdp:all"); send("upnp:rootdevice") } catch (e: Exception) {
                    log("M-SEARCH senden fehlgeschlagen: ${e.javaClass.simpleName}: ${e.message}")
                    if (e.message?.contains("EPERM") == true) log("→ EPERM bei UDP/Multicast ist das typische Zeichen der gesperrten Zugriffe aufs lokale Netz (Android 17).")
                    return@withContext emptySet()
                }
                val start = System.currentTimeMillis()
                val end = start + 5000
                var resent = false
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < end) {
                    if (!resent && System.currentTimeMillis() - start > 1500) { runCatching { send("ssdp:all") }; resent = true }
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        sock.receive(p)
                        val lines = String(p.data, 0, p.length).split("\r\n")
                        if (!lines.first().startsWith("HTTP/1.1 200")) continue
                        fun h(n: String) = lines.firstOrNull { it.startsWith("$n:", ignoreCase = true) }?.substringAfter(':')?.trim().orEmpty()
                        replies += Reply(p.address.hostAddress.orEmpty(), h("ST"), h("SERVER"), h("LOCATION"))
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        } finally {
            if (lock.isHeld) lock.release()
        }

        val byIp = replies.groupBy { it.ip }
        log("${replies.size} Antworten von ${byIp.size} Geräten")
        if (byIp.isEmpty()) return@withContext emptySet()

        val http = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).apply {
            if (net != null) socketFactory(net.socketFactory)
        }.build()
        val gate = Semaphore(8)
        val lines = coroutineScope {
            byIp.entries.sortedBy { ipKey(it.key) }.map { (ip, rs) ->
                async {
                    gate.withPermit {
                        // only follow descriptions that point back to the replying host
                        val loc = rs.map { it.location }.firstOrNull { it.toHttpUrlOrNull()?.host == ip }
                        val d = loc?.let { runCatching { describe(http, it) }.getOrNull() }
                        val server = rs.firstOrNull { it.server.isNotEmpty() }?.server?.take(50).orEmpty()
                        "  ${ip.padEnd(15)} ${d ?: "(keine Beschreibung)"} · $server · ${rs.map { it.st }.distinct().size} ST"
                    }
                }
            }.awaitAll()
        }
        lines.forEach(log)
        byIp.keys
    }

    private fun describe(c: OkHttpClient, url: String): String? =
        c.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val dev = XmlLite.parse(r.body.string()).find("device") ?: return null
            listOf(dev.text("friendlyName"), "${dev.text("manufacturer")} ${dev.text("modelName")}".trim(), dev.text("deviceType").substringAfter("device:").substringBefore(':'))
                .filter { it.isNotBlank() }.joinToString(" | ")
        }
}
