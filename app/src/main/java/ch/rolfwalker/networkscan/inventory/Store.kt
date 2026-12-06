package ch.rolfwalker.networkscan.inventory

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File

/** The inventory lives in one JSON file (a home network has about a hundred devices). */
object Store {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** The first place keeps the original file name, so inventories from before the places feature stay in place. */
    private fun file(ctx: Context, place: String) = File(ctx.filesDir, if (place == PlaceBook.HOME) "inventory.json" else "inventory-$place.json")

    fun load(ctx: Context, place: String = PlaceBook.HOME): Inventory =
        runCatching { json.decodeFromString<Inventory>(file(ctx, place).readText()) }.getOrDefault(Inventory())

    fun delete(ctx: Context, place: String) { file(ctx, place).delete() }

    fun save(ctx: Context, inv: Inventory, place: String = PlaceBook.HOME) {
        val f = file(ctx, place)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(Inventory.serializer(), inv))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
