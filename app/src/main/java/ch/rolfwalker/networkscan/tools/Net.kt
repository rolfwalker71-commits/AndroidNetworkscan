package ch.rolfwalker.networkscan.tools

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/** Shared helpers of the network tools. */
object Net {
    /** state 1 = open (connected), 0 = closed (refused), -1 = no answer; ms is the time until the answer. */
    class Tcp(val state: Int, val ms: Double)

    suspend fun tcpProbe(net: Network?, host: String, port: Int, timeoutMs: Int = 1500): Tcp = withContext(Dispatchers.IO) {
        val s = try { net?.socketFactory?.createSocket() ?: Socket() } catch (e: Exception) { return@withContext Tcp(-1, 0.0) }
        val t0 = System.nanoTime()
        try {
            s.connect(InetSocketAddress(host, port), timeoutMs); Tcp(1, (System.nanoTime() - t0) / 1e6)
        } catch (e: ConnectException) {
            if (e.message?.contains("refused", true) == true) Tcp(0, (System.nanoTime() - t0) / 1e6) else Tcp(-1, 0.0)
        } catch (e: Exception) { Tcp(-1, 0.0) } finally { runCatching { s.close() } }
    }

    /** Time in ms until the host answered a TCP connect (an RST counts as an answer); null on timeout or unreachable. */
    suspend fun tcpTime(net: Network?, host: String, port: Int, timeoutMs: Int = 1500): Double? =
        tcpProbe(net, host, port, timeoutMs).let { if (it.state >= 0) it.ms else null }

    class IcmpResult(val ms: Double?, val from: String?, val ttl: Int?, val reached: Boolean, val ttlExceeded: Boolean, val raw: String)

    private val TIME = Regex("time[=<]([0-9.]+)")
    private val TTL = Regex("ttl=(\\d+)", RegexOption.IGNORE_CASE)
    private val FROM = Regex("[Ff]rom ([0-9a-fA-F.:]+)")

    /** One ICMP echo through the system ping binary (apps cannot open raw ICMP sockets). [ttl] limits hops for traceroute. */
    suspend fun icmp(host: String, timeoutS: Int = 1, ttl: Int? = null): IcmpResult = withContext(Dispatchers.IO) {
        val cmd = mutableListOf("/system/bin/ping", "-c", "1", "-W", timeoutS.toString())
        if (ttl != null) { cmd += "-t"; cmd += ttl.toString() }
        cmd += host
        val t0 = System.nanoTime()
        try {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor((timeoutS + 2).toLong(), TimeUnit.SECONDS)) p.destroyForcibly()
            val wall = (System.nanoTime() - t0) / 1e6
            val reached = out.contains("bytes from", true) && TIME.containsMatchIn(out)
            val exceeded = out.contains("exceeded", true)
            IcmpResult(
                ms = TIME.find(out)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.0..10_000.0 } ?: if (exceeded || reached) wall else null,
                from = FROM.find(out)?.groupValues?.get(1)?.trimEnd(':'), ttl = TTL.find(out)?.groupValues?.get(1)?.toIntOrNull(),
                reached = reached, ttlExceeded = exceeded, raw = out,
            )
        } catch (e: Exception) {
            IcmpResult(null, null, null, false, false, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    val SERVICES = mapOf(
        20 to "FTP-Daten", 21 to "FTP", 22 to "SSH", 23 to "Telnet", 25 to "SMTP", 53 to "DNS", 67 to "DHCP", 80 to "HTTP", 110 to "POP3",
        111 to "RPC", 123 to "NTP", 135 to "MS-RPC", 139 to "NetBIOS", 143 to "IMAP", 161 to "SNMP", 389 to "LDAP", 443 to "HTTPS", 445 to "SMB",
        465 to "SMTPS", 515 to "LPD (Drucker)", 548 to "AFP", 554 to "RTSP (Kamera)", 587 to "SMTP (Submission)", 631 to "IPP (Drucker)", 636 to "LDAPS",
        873 to "rsync", 993 to "IMAPS", 995 to "POP3S", 1080 to "SOCKS", 1194 to "OpenVPN", 1433 to "SQL Server", 1883 to "MQTT", 1900 to "UPnP",
        2049 to "NFS", 3000 to "Web-App", 3306 to "MySQL", 3389 to "RDP", 3478 to "STUN", 5000 to "Synology DSM / UPnP", 5001 to "Synology DSM (TLS)",
        5060 to "SIP", 5353 to "mDNS", 5432 to "PostgreSQL", 5555 to "ADB", 5900 to "VNC", 6379 to "Redis", 7000 to "AirPlay", 8000 to "HTTP-Alt",
        8008 to "Chromecast", 8009 to "Chromecast", 8080 to "HTTP-Proxy/Alt", 8123 to "Home Assistant", 8443 to "HTTPS-Alt", 8883 to "MQTT (TLS)",
        9000 to "Web-UI", 9100 to "Drucker (RAW)", 32400 to "Plex", 49152 to "UPnP", 62078 to "iPhone-Sync (Apple)",
    )

    val COMMON_PORTS: List<Int> = SERVICES.keys.sorted()
}

/** A reachability probe: real ICMP through the ping binary, falling back to a TCP connect where ICMP is blocked. */
suspend fun probeMs(net: Network?, host: String): Pair<Double?, String> {
    val r = Net.icmp(host)
    if (r.reached && r.ms != null) return r.ms to "ICMP"
    for (p in intArrayOf(443, 80, 53)) Net.tcpTime(net, host, p, 1200)?.let { return it to "TCP $p" }
    return null to "–"
}
