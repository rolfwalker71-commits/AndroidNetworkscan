package ch.rolfwalker.networkscan.probe

typealias Log = (String) -> Unit

enum class Step(val title: String) {
    NET("Netz"),
    FRITZ("Fritz!Box (TR-064)"),
    MDNS("mDNS / Bonjour"),
    SSDP("SSDP / UPnP"),
    SWEEP("TCP-Sweep"),
}

/** Cross-check of the discovery methods: how much of the Fritz!Box's device list do the scans find on their own? */
fun summary(found: Map<Step, Set<String>>): List<String> {
    val fritz = found[Step.FRITZ]
    val scans = listOf(Step.MDNS, Step.SSDP, Step.SWEEP).filter { it in found }
    if (fritz == null && scans.isEmpty()) return emptyList()
    val out = mutableListOf<String>()
    out += buildString {
        append("Geräte pro Methode:")
        fritz?.let { append("  Fritz!Box aktiv ${it.size}") }
        scans.forEach { append("  ${it.title.substringBefore(' ')} ${found.getValue(it).size}") }
    }
    val scanned = scans.flatMap { found.getValue(it) }.toSet()
    if (fritz != null && scans.isNotEmpty()) {
        out += "Von ${fritz.size} aktiven Fritz!Box-Geräten sehen die Scans zusammen ${fritz.count { it in scanned }}."
        val onlyScan = (scanned - fritz).sortedBy { ipKey(it) }
        if (onlyScan.isNotEmpty()) out += "Nur durch Scans (nicht in der Fritz!Box-Liste): ${onlyScan.joinToString()}"
        val onlyFritz = fritz.count { it !in scanned }
        if (onlyFritz > 0) out += "Nur die Fritz!Box kennt: $onlyFritz Geräte (kein Scan hat sie gesehen)."
    }
    scans.forEach { s ->
        val set = found.getValue(s)
        if (fritz != null) out += "${s.title}: ${set.count { it in fritz }} von ${set.size} stehen in der Fritz!Box-Liste."
    }
    return out
}

fun ipKey(ip: String): Long {
    val p = ip.split('.')
    if (p.size != 4) return Long.MAX_VALUE
    return p.fold(0L) { acc, s -> (acc shl 8) or ((s.toLongOrNull() ?: return Long.MAX_VALUE) and 255) }
}
