package ch.rolfwalker.networkscan.inventory

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File

/** The inventory lives in one JSON file (a home network has about a hundred devices). */
object Store {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun file(ctx: Context) = File(ctx.filesDir, "inventory.json")

    fun load(ctx: Context): Inventory = runCatching { json.decodeFromString<Inventory>(file(ctx).readText()) }.getOrDefault(Inventory())

    fun save(ctx: Context, inv: Inventory) {
        val f = file(ctx)
        val tmp = File(f.parentFile, "inventory.json.tmp")
        tmp.writeText(json.encodeToString(Inventory.serializer(), inv))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
