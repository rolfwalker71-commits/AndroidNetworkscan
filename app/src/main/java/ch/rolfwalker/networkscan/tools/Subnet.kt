package ch.rolfwalker.networkscan.tools

/** Offline IPv4 subnet calculator. Accepts "a.b.c.d/24", "a.b.c.d 255.255.255.0" or a plain address (→ /24). */
object Subnet {
    class Result(
        val address: String, val prefix: Int, val mask: String, val wildcard: String, val network: String, val broadcast: String,
        val first: String, val last: String, val hosts: Long, val kind: String, val maskBinary: String,
    )

    fun parse(input: String): Result? {
        val t = input.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return null
        val (addrPart, maskPart) = when {
            "/" in t -> t.substringBefore('/').trim() to t.substringAfter('/').trim()
            " " in t -> t.substringBefore(' ') to t.substringAfter(' ')
            else -> t to "24"
        }
        val ip = toInt(addrPart) ?: return null
        val prefix = if ('.' in maskPart) maskToPrefix(toInt(maskPart) ?: return null) ?: return null
        else maskPart.toIntOrNull()?.takeIf { it in 0..32 } ?: return null
        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val net = ip and mask
        val bc = net or (mask.inv() and 0xFFFFFFFFL)
        val hosts = when (prefix) { 32 -> 1L; 31 -> 2L; else -> (1L shl (32 - prefix)) - 2 }
        val first = if (prefix >= 31) net else net + 1
        val last = if (prefix >= 31) bc else bc - 1
        return Result(
            fmt(ip), prefix, fmt(mask), fmt(mask.inv() and 0xFFFFFFFFL), fmt(net), fmt(bc), fmt(first), fmt(last), hosts, kind(ip),
            fmt(mask).split('.').joinToString(".") { it.toInt().toString(2).padStart(8, '0') },
        )
    }

    fun toInt(s: String): Long? {
        val p = s.trim().split('.')
        if (p.size != 4) return null
        var v = 0L
        for (x in p) { val n = x.toIntOrNull() ?: return null; if (n !in 0..255) return null; v = (v shl 8) or n.toLong() }
        return v
    }

    fun fmt(v: Long) = "${(v shr 24) and 255}.${(v shr 16) and 255}.${(v shr 8) and 255}.${v and 255}"

    /** null when the mask is not contiguous (e.g. 255.0.255.0). */
    fun maskToPrefix(m: Long): Int? {
        val p = java.lang.Long.bitCount(m)
        val expect = if (p == 0) 0L else (0xFFFFFFFFL shl (32 - p)) and 0xFFFFFFFFL
        return if (expect == m) p else null
    }

    fun kind(ip: Long): String {
        val a = (ip shr 24).toInt(); val b = ((ip shr 16) and 255).toInt()
        return when {
            a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) -> "Privat (RFC 1918)"
            a == 127 -> "Loopback"
            a == 169 && b == 254 -> "Link-Local (APIPA)"
            a == 100 && b in 64..127 -> "CGNAT (Provider-intern)"
            a in 224..239 -> "Multicast"
            a >= 240 -> "Reserviert"
            a == 0 -> "Dieses Netz"
            else -> "Öffentlich"
        }
    }
}
