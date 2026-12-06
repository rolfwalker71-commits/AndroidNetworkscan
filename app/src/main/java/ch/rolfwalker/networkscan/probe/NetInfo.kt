package ch.rolfwalker.networkscan.probe

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address

/**
 * Android 17 blocks LAN traffic unless the runtime permission ACCESS_LOCAL_NETWORK (group NEARBY_DEVICES) is granted:
 * TCP connects time out, UDP/multicast sends fail with EPERM, NsdManager reports FAILURE_PERMISSION_DENIED (7).
 * Only the router's DNS on port 53 stays reachable. The OS only knows the permission from API 37 on.
 */
object LocalNet {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    const val WARNING = "WARNUNG: Zugriff aufs lokale Netz ist nicht erlaubt. Android 17 blockiert dann TCP (Timeout), UDP/Multicast (EPERM) und mDNS (Code 7); Ergebnisse sind unvollständig."

    fun required() = android.os.Build.VERSION.SDK_INT >= 37
    fun granted(ctx: Context) =
        !required() || androidx.core.content.ContextCompat.checkSelfPermission(ctx, PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

data class NetSnapshot(
    val network: Network?,
    val isWifi: Boolean,
    val ip: Inet4Address?,
    val prefix: Int,
    val gateway: Inet4Address?,
    val dns: List<String>,
    val domain: String?,
    val interfaceName: String?,
)

object NetInfo {
    /** Prefers the Wi-Fi network (even if mobile data is the default), else the active one. */
    @Suppress("DEPRECATION")
    fun snapshot(ctx: Context): NetSnapshot {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val wifi = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        val net = wifi ?: cm.activeNetwork
        val lp = net?.let { cm.getLinkProperties(it) }
        val addr = lp?.linkAddresses?.firstOrNull { it.address is Inet4Address }
        val gw = lp?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway as? Inet4Address
        return NetSnapshot(
            network = net,
            isWifi = wifi != null,
            ip = addr?.address as? Inet4Address,
            prefix = addr?.prefixLength ?: 24,
            gateway = gw,
            dns = lp?.dnsServers?.map { it.hostAddress.orEmpty() }.orEmpty(),
            domain = lp?.domains,
            interfaceName = lp?.interfaceName,
        )
    }

    /** All host addresses of the own subnet (limited to /24 … /30 so a sweep stays short), without the own address. */
    fun subnetHosts(s: NetSnapshot): List<String> {
        val ip = s.ip ?: return emptyList()
        val prefix = s.prefix.coerceIn(24, 30)
        val a = ip.address
        val v = a.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 255) }
        val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val net = v and mask
        val count = (1L shl (32 - prefix)) - 2
        return (1..count).map { net + it }.filter { it != v }
            .map { "${(it shr 24) and 255}.${(it shr 16) and 255}.${(it shr 8) and 255}.${it and 255}" }
    }

    suspend fun describe(ctx: Context, s: NetSnapshot): List<String> = withContext(Dispatchers.IO) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        buildList {
            add("Verbindung: ${if (s.network == null) "keine" else if (s.isWifi) "WLAN" else "kein WLAN (Mobilfunk oder anderes)"}, Schnittstelle ${s.interfaceName ?: "?"}")
            add("Eigene IPv4: ${s.ip?.hostAddress ?: "–"}/${s.prefix}")
            add("Gateway: ${s.gateway?.hostAddress ?: "–"}")
            add("DNS: ${s.dns.joinToString().ifEmpty { "–" }}  Domain: ${s.domain ?: "–"}")
            val caps = s.network?.let { cm.getNetworkCapabilities(it) }
            (caps?.transportInfo as? WifiInfo)?.let { w ->
                add("WLAN: ${band(w.frequency)} (${w.frequency} MHz) · Signal ${w.rssi} dBm · TX ${w.txLinkSpeedMbps} / RX ${w.rxLinkSpeedMbps} Mbit/s · ${standard(w.wifiStandard)}")
            }
            add("Zugriff aufs lokale Netz (ACCESS_LOCAL_NETWORK): " + when {
                !LocalNet.required() -> "vom System nicht verlangt (API ${android.os.Build.VERSION.SDK_INT})"
                LocalNet.granted(ctx) -> "erlaubt"
                else -> "FEHLT"
            })
            add("Sweep-Bereich: ${subnetHosts(s).size} Adressen")
            add("/proc/net/arp: ${arp()}")
            add("ip neigh: ${neigh()}")
        }
    }

    private fun band(mhz: Int) = when {
        mhz in 2400..2500 -> "2,4 GHz"
        mhz in 4900..5900 -> "5 GHz"
        mhz >= 5925 -> "6 GHz"
        else -> "?"
    }

    private fun standard(v: Int) = when (v) {
        1 -> "802.11a/b/g"
        4 -> "802.11n (Wi-Fi 4)"
        5 -> "802.11ac (Wi-Fi 5)"
        6 -> "802.11ax (Wi-Fi 6)"
        8 -> "802.11be (Wi-Fi 7)"
        else -> "Standard $v"
    }

    /** Does the system still let an app read the ARP table (needed for MAC addresses without the router)? */
    private fun arp(): String = try {
        val n = File("/proc/net/arp").readLines().size - 1
        "lesbar, $n Einträge"
    } catch (e: Exception) {
        "gesperrt (${e.javaClass.simpleName}: ${e.message?.take(60)})"
    }

    private fun neigh(): String = try {
        val p = ProcessBuilder("ip", "neigh").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        if (out.isEmpty()) "leer" else "${out.lines().size} Zeilen, erste: ${out.lines().first().take(80)}"
    } catch (e: Exception) {
        "nicht ausführbar (${e.message?.take(60)})"
    }
}
