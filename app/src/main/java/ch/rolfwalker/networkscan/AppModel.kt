package ch.rolfwalker.networkscan

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ch.rolfwalker.networkscan.inventory.Inventory
import ch.rolfwalker.networkscan.inventory.Merge
import ch.rolfwalker.networkscan.inventory.ScanEngine
import ch.rolfwalker.networkscan.inventory.Oui
import ch.rolfwalker.networkscan.inventory.Place
import ch.rolfwalker.networkscan.inventory.PlaceBook
import ch.rolfwalker.networkscan.inventory.Places
import ch.rolfwalker.networkscan.inventory.Store
import ch.rolfwalker.networkscan.inventory.Vendors
import ch.rolfwalker.networkscan.inventory.Wol
import ch.rolfwalker.networkscan.probe.LocalNet
import ch.rolfwalker.networkscan.probe.NetInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds the inventory, the router login and the running scan; survives rotation. */
class AppModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("fritz", Context.MODE_PRIVATE)

    var host by mutableStateOf(prefs.getString("host", "").orEmpty())
    var user by mutableStateOf(prefs.getString("user", "").orEmpty())
    var pass by mutableStateOf(prefs.getString("pass", null)?.let { SecretStore.decrypt(it) }.orEmpty())
    var keepPass by mutableStateOf(prefs.getBoolean("keep", true))

    private val oui: Map<String, String> by lazy { Oui.load(app) }

    /** Known places (networks); each has its own inventory. */
    var book by mutableStateOf(Places.load(app))
        private set
    val place: Place get() = book.current

    /** Fingerprint of the network the phone is in right now (null when offline). */
    var currentNet by mutableStateOf<String?>(null)
        private set

    /** The current network is unknown (no place claims it) or belongs to another place than the active one. */
    sealed interface NetHint {
        data class Unknown(val net: String) : NetHint
        data class Other(val place: Place) : NetHint
    }
    val netHint: NetHint? get() {
        val n = currentNet ?: return null
        if (n in place.nets) return null
        val owner = book.places.firstOrNull { n in it.nets }
        return if (owner != null) NetHint.Other(owner) else if (place.nets.isEmpty()) null else NetHint.Unknown(n)
    }

    fun refreshNetwork() {
        currentNet = Places.fingerprint(NetInfo.snapshot(app))
        // the very first network the app sees belongs to the first place
        val n = currentNet
        if (n != null && book.places.all { it.nets.isEmpty() }) saveBook(book.copy(places = book.places.map { if (it.id == book.active) it.copy(nets = listOf(n)) else it }))
    }

    private fun saveBook(b: PlaceBook) { book = b; viewModelScope.launch(Dispatchers.IO) { Places.save(app, b) } }

    fun switchPlace(id: String) {
        if (id == book.active || scanning || book.places.none { it.id == id }) return
        val learned = currentNet
        saveBook(book.copy(active = id, places = book.places.map { p -> if (p.id == id && learned != null && learned !in p.nets) p.copy(nets = p.nets + learned) else p }))
        inv = Vendors.annotate(Store.load(app, id), oui)
        errors = emptyList()
    }

    fun addPlace(name: String, router: Boolean) {
        val p = Place(Places.newId(), name.trim().ifBlank { "Neuer Standort" }, router, listOfNotNull(currentNet))
        saveBook(book.copy(places = book.places + p.copy(nets = if (currentNet in book.places.flatMap { it.nets }) emptyList() else p.nets)))
        switchPlace(p.id)
    }

    fun editPlace(id: String, name: String, router: Boolean) {
        saveBook(book.copy(places = book.places.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }, router = router) else it }))
    }

    fun deletePlace(id: String) {
        if (book.places.size < 2 || scanning) return
        val rest = book.places.filter { it.id != id }
        val next = if (book.active == id) rest.first().id else book.active
        if (book.active == id) { inv = Vendors.annotate(Store.load(app, next), oui) }
        saveBook(book.copy(places = rest, active = next))
        viewModelScope.launch(Dispatchers.IO) { Store.delete(app, id) }
    }

    var inv by mutableStateOf(Vendors.annotate(Store.load(app, book.active), oui))
        private set
    var scanning by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var errors by mutableStateOf<List<String>>(emptyList())
        private set

    /** Raw manufacturer of a MAC address from the bundled IEEE list (null when unknown or a random address). */
    fun vendorOf(mac: String): String? = Oui.lookup(oui, mac)
    val ouiSize get() = oui.size

    val hasLogin get() = user.isNotBlank() && pass.isNotBlank()

    fun saveCreds() {
        prefs.edit().putString("host", host).putString("user", user).putBoolean("keep", keepPass)
            .apply { if (keepPass && pass.isNotEmpty()) putString("pass", SecretStore.encrypt(pass)) else remove("pass") }
            .apply()
    }

    fun scan() {
        if (scanning) return
        if (!LocalNet.granted(app)) { errors = listOf(LocalNet.WARNING); return }
        viewModelScope.launch {
            scanning = true; errors = emptyList()
            try {
                saveCreds()
                val gateway = NetInfo.snapshot(app).gateway?.hostAddress.orEmpty()
                val useRouter = place.router && hasLogin
                val raw = ScanEngine.run(app, useRouter, host.trim().ifBlank { gateway }, user.trim(), pass) { status = it }
                errors = raw.errors
                if (raw.fritz != null || raw.scans != null) {
                    val next = Vendors.annotate(Merge.apply(inv, raw.fritz, raw.scans, raw.ownIp, System.currentTimeMillis()), oui)
                    inv = next
                    withContext(Dispatchers.IO) { Store.save(app, next, place.id) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                CrashLog.crumb("Scan: ${e.javaClass.simpleName}: ${e.message}")
                errors = listOf("Scan fehlgeschlagen: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                scanning = false; status = ""
            }
        }
    }

    fun edit(key: String, name: String, note: String) {
        update(inv.copy(devices = inv.devices.map { if (it.key == key) it.copy(customName = name.trim(), note = note.trim()) else it }))
    }

    fun forget(key: String) {
        update(inv.copy(devices = inv.devices.filter { it.key != key }))
    }

    private fun update(next: Inventory) {
        inv = next
        val id = place.id
        viewModelScope.launch(Dispatchers.IO) { Store.save(app, next, id) }
    }

    /** Wake-on-LAN, only on an explicit tap. Returns a message for the user. */
    suspend fun wake(mac: String): String = Wol.send(app, mac)
}
