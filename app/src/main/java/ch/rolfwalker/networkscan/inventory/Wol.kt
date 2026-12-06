package ch.rolfwalker.networkscan.inventory

import android.content.Context
import ch.rolfwalker.networkscan.probe.NetInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Wake-on-LAN magic packet (UDP, port 9) to the subnet broadcast and the global broadcast. Only sent on an explicit action. */
object Wol {
    suspend fun send(ctx: Context, mac: String): String = withContext(Dispatchers.IO) {
        val bytes = mac.split(':').mapNotNull { it.toIntOrNull(16)?.toByte() }
        if (bytes.size != 6) return@withContext "Ungültige MAC-Adresse"
        val packet = ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] }
        val snap = NetInfo.snapshot(ctx)
        val targets = buildList {
            snap.ip?.let { ip ->
                val v = ip.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 255) }
                val mask = (0xFFFFFFFFL shl (32 - snap.prefix)) and 0xFFFFFFFFL
                val bc = (v and mask) or (mask.inv() and 0xFFFFFFFFL)
                add("${(bc shr 24) and 255}.${(bc shr 16) and 255}.${(bc shr 8) and 255}.${bc and 255}")
            }
            add("255.255.255.255")
        }.distinct()
        try {
            DatagramSocket().use { s ->
                snap.network?.bindSocket(s)
                s.broadcast = true
                targets.forEach { s.send(DatagramPacket(packet, packet.size, InetAddress.getByName(it), 9)) }
            }
            "Weckpaket gesendet (${targets.joinToString()}). Das Gerät muss Wake-on-LAN unterstützen und eingeschaltet sein."
        } catch (e: Exception) {
            "Senden fehlgeschlagen: ${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
