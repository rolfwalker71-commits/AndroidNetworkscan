package ch.rolfwalker.networkscan.inventory

import android.content.Context
import ch.rolfwalker.networkscan.probe.NetSnapshot
import ch.rolfwalker.networkscan.tools.Subnet
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A place is one network with its own inventory (home, office, hotel …). [router] says whether the scan asks a Fritz!Box:
 * at the office or in a hotel there is none, so only the own scans (sweep, mDNS) run. [nets] are the networks
 * ("192.168.5.0/24|192.168.5.1") the app learned to belong to this place.
 */
@Serializable
data class Place(val id: String, val name: String, val router: Boolean = true, val nets: List<String> = emptyList())

@Serializable
data class PlaceBook(val places: List<Place> = listOf(Place(HOME, "Zuhause")), val active: String = HOME) {
    val current: Place get() = places.firstOrNull { it.id == active } ?: places.first()
    companion object { const val HOME = "home" }
}

object Places {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun file(ctx: Context) = File(ctx.filesDir, "places.json")

    fun load(ctx: Context): PlaceBook = runCatching { json.decodeFromString<PlaceBook>(file(ctx).readText()) }.getOrDefault(PlaceBook())

    fun save(ctx: Context, book: PlaceBook) {
        val f = file(ctx); val tmp = File(f.parentFile, "places.json.tmp")
        tmp.writeText(json.encodeToString(PlaceBook.serializer(), book))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** Network address, prefix and router address: tells networks apart (the router's MAC is not readable on Android). */
    fun fingerprint(s: NetSnapshot): String? {
        val ip = s.ip?.hostAddress ?: return null
        val r = Subnet.parse("$ip/${s.prefix}") ?: return null
        return "${r.network}/${r.prefix}|${s.gateway?.hostAddress.orEmpty()}"
    }

    fun newId(): String = java.util.UUID.randomUUID().toString().take(8)
}
