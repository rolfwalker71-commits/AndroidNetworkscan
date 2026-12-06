package ch.rolfwalker.networkscan.probe

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * TCP connect sweep over the own subnet. Without root there is no ICMP; but a host that answers a closed port
 * with RST is alive just as well as one with an open port, so both count. Hosts that silently drop everything
 * (many phones) stay invisible: the comparison with the router's list shows how many that are.
 */
object SweepProbe {
    private val QUICK = listOf(80, 443, 445, 22, 53, 8080, 62078, 5000, 9100, 554)
    private val FULL = listOf(21, 22, 23, 53, 80, 139, 443, 445, 515, 548, 554, 631, 1883, 3389, 5000, 5900, 8000, 8008, 8009, 8080, 8443, 9100, 62078)

    private const val NONE = 0
    private const val OPEN = 1
    private const val REFUSED = 2

    data class Hit(val ip: String, val open: List<Int>, val name: String?)

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run(snap: NetSnapshot, log: Log): Set<String> = scan(snap, log).map { it.ip }.toSet()

    suspend fun scan(snap: NetSnapshot, log: Log): List<Hit> = coroutineScope {
        val hosts = NetInfo.subnetHosts(snap)
        if (hosts.isEmpty()) { log("Keine eigene IPv4-Adresse, Sweep nicht möglich."); return@coroutineScope emptyList() }
        val net = snap.network
        val io = Dispatchers.IO.limitedParallelism(128)
        val t0 = System.currentTimeMillis()

        // phase 1: any sign of life (open port or RST) on a few common ports
        val alive = ConcurrentHashMap.newKeySet<String>()
        hosts.map { ip ->
            async(io) {
                for (p in QUICK) if (connect(net, ip, p, 250) != NONE) { alive += ip; break }
            }
        }.awaitAll()

        // phase 2: full port list on the hosts that answered
        val hits = alive.sortedBy { ipKey(it) }.map { ip ->
            async(io) {
                val open = FULL.map { p -> async(io) { p to connect(net, ip, p, 400) } }.awaitAll().filter { it.second == OPEN }.map { it.first }
                val name = withTimeoutOrNull(2000) { async(Dispatchers.IO) { reverse(ip) }.await() }
                Hit(ip, open, name)
            }
        }.awaitAll()

        log("${hosts.size} Adressen geprüft in ${"%.1f".format((System.currentTimeMillis() - t0) / 1000.0)} s, ${hits.size} antworten")
        hits.forEach { h ->
            log("  ${h.ip.padEnd(15)} ${if (h.open.isEmpty()) "kein offener Port (nur RST)" else "offen: " + h.open.joinToString(",")}${h.name?.let { " · $it" }.orEmpty()}")
        }
        hits
    }

    private fun connect(net: Network?, ip: String, port: Int, timeoutMs: Int): Int {
        val s = try { net?.socketFactory?.createSocket() ?: Socket() } catch (e: Exception) { return NONE }
        return try {
            s.connect(InetSocketAddress(ip, port), timeoutMs)
            OPEN
        } catch (e: ConnectException) {
            if (e.message?.contains("refused", ignoreCase = true) == true) REFUSED else NONE
        } catch (e: Exception) {
            NONE
        } finally {
            runCatching { s.close() }
        }
    }

    private fun reverse(ip: String): String? = runCatching {
        InetAddress.getByName(ip).canonicalHostName.takeIf { it != ip }
    }.getOrNull()
}
