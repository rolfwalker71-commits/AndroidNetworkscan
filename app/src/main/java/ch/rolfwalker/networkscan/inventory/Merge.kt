package ch.rolfwalker.networkscan.inventory

/**
 * Combines the previous inventory with a new router list and new scan results.
 * The router is the main source (it knows MACs); scans add ports, services and devices the router does not list.
 */
object Merge {
    fun apply(prev: Inventory, fritz: FritzData?, scans: List<ScanInfo>?, ownIp: String?, now: Long): Inventory {
        val first = prev.lastScan == 0L
        val byKey = LinkedHashMap<String, Device>()
        prev.devices.forEach { byKey[it.key] = it }

        if (fritz != null) {
            // the router lists some MACs twice (an active and a stale entry): the active one wins
            val hosts = fritz.hosts.filter { it.mac.isNotBlank() }.groupBy { it.mac }.map { (_, l) -> l.firstOrNull { it.active } ?: l.last() }
            val listed = hosts.map { it.mac }.toSet()
            byKey.replaceAll { k, d -> if (k in listed || d.mac == null) d else d.copy(fritzActive = false) }
            for (h in hosts) {
                val old = byKey[h.mac] ?: Device(key = h.mac, mac = h.mac)
                byKey[h.mac] = old.copy(
                    ip = h.ip.ifBlank { old.ip },
                    fritzName = h.friendly.ifBlank { h.name },
                    model = h.model.ifBlank { old.model },
                    deviceClass = h.deviceClass.ifBlank { old.deviceClass },
                    iface = h.iface.ifBlank { old.iface },
                    speed = h.speed ?: old.speed,
                    guest = h.guest,
                    fritzActive = h.active,
                )
            }
        }

        if (scans != null) {
            byKey.replaceAll { _, d -> d.copy(scanSeen = false) }
            for (s in scans) {
                val candidates = byKey.values.filter { it.ip == s.ip }
                val target = candidates.firstOrNull { it.fritzActive } ?: candidates.maxByOrNull { it.lastSeen }
                val k = target?.key ?: "ip:${s.ip}"
                val base = target ?: Device(key = k, ip = s.ip)
                byKey[k] = base.copy(
                    scanSeen = true,
                    ports = s.ports.ifEmpty { base.ports },
                    services = s.services.ifEmpty { base.services },
                    reverseName = s.reverseName ?: base.reverseName,
                    mdnsName = s.mdnsName ?: base.mdnsName,
                )
            }
            // a scan-only entry becomes obsolete as soon as the router knows a MAC for that address
            val macIps = byKey.values.filter { it.mac != null && it.present }.mapNotNull { it.ip }.toSet()
            byKey.keys.filter { it.startsWith("ip:") && byKey.getValue(it).ip in macIps }.forEach { byKey.remove(it) }
        }

        val added = mutableListOf<String>(); val gone = mutableListOf<String>(); val back = mutableListOf<String>()
        val devices = byKey.values.map { d ->
            val before = prev.devices.firstOrNull { it.key == d.key }
            val nowPresent = d.present
            val wasPresent = before?.present ?: false
            val isNew = !first && before == null && nowPresent
            val isGone = before != null && wasPresent && !nowPresent
            val isBack = !first && before != null && !wasPresent && nowPresent
            if (isNew) added += d.key
            if (isGone) gone += d.key
            if (isBack) back += d.key
            d.copy(
                firstSeen = before?.firstSeen ?: now,
                lastSeen = if (nowPresent) now else d.lastSeen,
                isNew = isNew, isGone = isGone, isBack = isBack,
            )
        }
        return prev.copy(
            devices = devices,
            mesh = fritz?.mesh ?: prev.mesh,
            router = fritz?.router ?: prev.router,
            lastScan = now,
            diff = Diff(now, added, gone, back),
            ownIp = ownIp ?: prev.ownIp,
        )
    }
}
