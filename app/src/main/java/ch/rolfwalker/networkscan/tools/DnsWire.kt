package ch.rolfwalker.networkscan.tools

import android.net.DnsResolver
import android.net.Network
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.InetAddress
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** DNS lookups of any record type through the system resolver (raw query) plus a small wire-format parser. */
object DnsWire {
    val TYPES = linkedMapOf("A" to 1, "AAAA" to 28, "MX" to 15, "TXT" to 16, "NS" to 2, "CNAME" to 5, "SOA" to 6, "PTR" to 12)
    private val NAMES = TYPES.entries.associate { it.value to it.key }

    class Record(val name: String, val type: String, val ttl: Long, val data: String)
    class Reply(val rcode: Int, val answers: List<Record>) {
        val rcodeText get() = when (rcode) { 0 -> "OK"; 1 -> "Formatfehler"; 2 -> "Serverfehler"; 3 -> "Name existiert nicht (NXDOMAIN)"; 5 -> "Abgelehnt"; else -> "Fehlercode $rcode" }
    }

    class Result(val reply: Reply, val ms: Double)

    suspend fun query(net: Network?, name: String, type: Int): Result {
        val t0 = System.nanoTime()
        val bytes = suspendCancellableCoroutine { c ->
            val signal = CancellationSignal()
            c.invokeOnCancellation { signal.cancel() }
            DnsResolver.getInstance().rawQuery(net, name, DnsResolver.CLASS_IN, type, DnsResolver.FLAG_EMPTY, Executor { it.run() }, signal,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) { if (c.isActive) c.resume(answer) }
                    override fun onError(error: DnsResolver.DnsException) { if (c.isActive) c.resumeWithException(error) }
                })
        }
        return Result(parse(bytes), (System.nanoTime() - t0) / 1e6)
    }

    fun reverseName(ip: String): String? {
        val p = ip.split('.')
        return if (p.size == 4 && p.all { it.toIntOrNull() in 0..255 }) p.reversed().joinToString(".") + ".in-addr.arpa" else null
    }

    fun parse(b: ByteArray): Reply {
        fun u16(o: Int) = ((b[o].toInt() and 255) shl 8) or (b[o + 1].toInt() and 255)
        fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()
        val rcode = b[3].toInt() and 15
        val qd = u16(4); val an = u16(6)
        var o = 12
        repeat(qd) { o = readName(b, o).second + 4 }
        val out = mutableListOf<Record>()
        repeat(an) {
            val (name, next) = readName(b, o)
            val type = u16(next); val ttl = u32(next + 4); val len = u16(next + 8); val d = next + 10
            val data = when (type) {
                1 -> if (len == 4) InetAddress.getByAddress(b.copyOfRange(d, d + 4)).hostAddress.orEmpty() else "?"
                28 -> if (len == 16) InetAddress.getByAddress(b.copyOfRange(d, d + 16)).hostAddress.orEmpty() else "?"
                2, 5, 12 -> readName(b, d).first
                15 -> "${u16(d)} ${readName(b, d + 2).first}"
                16 -> {
                    val sb = StringBuilder(); var p = d
                    while (p < d + len) { val l = b[p].toInt() and 255; sb.append(String(b, p + 1, l, Charsets.UTF_8)); p += 1 + l }
                    sb.toString()
                }
                6 -> {
                    val (m, n1) = readName(b, d); val (r, n2) = readName(b, n1)
                    "$m $r serial ${u32(n2)} refresh ${u32(n2 + 4)} retry ${u32(n2 + 8)} expire ${u32(n2 + 12)} min ${u32(n2 + 16)}"
                }
                else -> "(Typ $type, $len Bytes)"
            }
            out += Record(name, NAMES[type] ?: "Typ $type", ttl, data)
            o = d + len
        }
        return Reply(rcode, out)
    }

    /** Reads a (possibly compressed) name; returns it with the offset right after it in the original position. */
    private fun readName(b: ByteArray, start: Int): Pair<String, Int> {
        val sb = StringBuilder(); var o = start; var end = -1; var hops = 0
        while (hops++ < 64) {
            val l = b[o].toInt() and 255
            when {
                l == 0 -> { if (end < 0) end = o + 1; break }
                l and 0xC0 == 0xC0 -> { if (end < 0) end = o + 2; o = ((l and 0x3F) shl 8) or (b[o + 1].toInt() and 255) }
                else -> { if (sb.isNotEmpty()) sb.append('.'); sb.append(String(b, o + 1, l, Charsets.UTF_8)); o += 1 + l }
            }
        }
        return (if (sb.isEmpty()) "." else sb.toString()) to (if (end < 0) o else end)
    }
}
