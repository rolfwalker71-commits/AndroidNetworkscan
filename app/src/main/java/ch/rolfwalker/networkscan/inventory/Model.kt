package ch.rolfwalker.networkscan.inventory

import kotlinx.serialization.Serializable

/** One entry of the router's host list (the router can list the same IP twice, so the MAC is the identity). */
@Serializable
data class FritzHost(
    val ip: String,
    val mac: String,
    val active: Boolean,
    val name: String,
    val friendly: String,
    val iface: String,
    val speed: Int?,
    val model: String,
    val deviceClass: String,
    val guest: Boolean,
)

@Serializable
data class MeshNode(val uid: String, val name: String, val model: String, val role: String, val macs: List<String>)

@Serializable
data class MeshLink(val a: String, val b: String, val type: String, val state: String, val rx: Long?, val tx: Long?)

@Serializable
data class Mesh(val nodes: List<MeshNode> = emptyList(), val links: List<MeshLink> = emptyList())

@Serializable
data class RouterInfo(val model: String = "", val firmware: String = "", val wanType: String = "", val wanDown: Long? = null, val wanUp: Long? = null)

class FritzData(val hosts: List<FritzHost>, val mesh: Mesh, val router: RouterInfo, val notes: List<String>)

/** What the scans (sweep, mDNS) learned about one IP. */
class ScanInfo(val ip: String, val ports: List<Int>, val reverseName: String?, val services: List<String>, val mdnsName: String?)

/** A device of the inventory. [key] is the MAC (lower case); devices only a scan knows get "ip:<address>". */
@Serializable
data class Device(
    val key: String,
    val mac: String? = null,
    val ip: String? = null,
    val fritzName: String = "",
    val reverseName: String = "",
    val mdnsName: String = "",
    val customName: String = "",
    val note: String = "",
    val model: String = "",
    val deviceClass: String = "",
    val iface: String = "",
    val speed: Int? = null,
    val guest: Boolean = false,
    /** The router lists it as active. */
    val fritzActive: Boolean = false,
    /** A scan of the last run saw it alive. */
    val scanSeen: Boolean = false,
    val ports: List<Int> = emptyList(),
    val services: List<String> = emptyList(),
    val firstSeen: Long = 0,
    /** Last time it counted as present (router active or scan alive). */
    val lastSeen: Long = 0,
    val isNew: Boolean = false,
    val isBack: Boolean = false,
    val isGone: Boolean = false,
    /** Manufacturer / brand and where it was derived from (MAC prefix, name, service). */
    val vendor: String = "",
    val brandKey: String = "",
    val brandSource: String = "",
) {
    val present get() = fritzActive || scanSeen
    val randomMac get() = mac?.let { isRandomMac(it) } ?: false

    /** The router's name wins over reverse DNS (which can name the wrong host). */
    val displayName: String
        get() = customName.ifBlank { fritzName }.ifBlank { mdnsName }.ifBlank { reverseName }.ifBlank { ip ?: mac ?: key }

    val category: String get() = classify(this)
}

/** Locally administered bit (0x02 of the first octet): privacy MACs of phones and PCs that change per network. */
fun isRandomMac(mac: String): Boolean = mac.take(2).toIntOrNull(16)?.let { it and 0x02 != 0 } ?: false

@Serializable
data class Diff(val time: Long = 0, val added: List<String> = emptyList(), val gone: List<String> = emptyList(), val back: List<String> = emptyList())

@Serializable
data class Inventory(
    val devices: List<Device> = emptyList(),
    val mesh: Mesh = Mesh(),
    val router: RouterInfo = RouterInfo(),
    val lastScan: Long = 0,
    val diff: Diff = Diff(),
    val ownIp: String = "",
)

/** Rough device kind from router class, mDNS services and open ports. Order matters: most specific first. */
fun classify(d: Device): String {
    val s = d.services.joinToString(" ").lowercase()
    val cls = d.deviceClass.lowercase()
    val model = d.model.lowercase()
    return when {
        "fritz" in model || d.fritzName.equals("fritz.box", ignoreCase = true) -> "Fritz!Box / Repeater"
        "_ipp" in s || "_printer" in s || 9100 in d.ports || 631 in d.ports || 515 in d.ports -> "Drucker"
        "_googlecast" in s || "_airplay" in s || "_raop" in s || "_androidtvremote" in s || "_sonos" in s || 8008 in d.ports || 8009 in d.ports -> "Media / TV"
        "_hap" in s || "_matter" in s || "_hue" in s || "_esphome" in s || 1883 in d.ports -> "Smart Home"
        554 in d.ports -> "Kamera"
        "_smb" in s || 445 in d.ports || 548 in d.ports || 5000 in d.ports -> "Computer / NAS"
        "_ssh" in s || 22 in d.ports -> "Server"
        "phone" in cls || "mobile" in cls -> "Smartphone"
        d.iface.contains("802.11") -> "WLAN-Gerät"
        else -> "Gerät"
    }
}

/**
 * WAN link rate in Mbit/s. The router reports bit/s on DSL but kbit/s on fibre/Ethernet WAN
 * (seen on a 5530 Fiber: raw 1000000 for a 1 Gbit/s link).
 */
fun wanMbit(raw: Long?, accessType: String): Long? {
    if (raw == null) return null
    val kbit = accessType.contains("Fiber", ignoreCase = true) || accessType.contains("Ethernet", ignoreCase = true)
    return if (kbit) raw / 1000 else raw / 1_000_000
}
