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

    var inv by mutableStateOf(Vendors.annotate(Store.load(app), oui))
        private set
    var scanning by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var errors by mutableStateOf<List<String>>(emptyList())
        private set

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
                val raw = ScanEngine.run(app, host.trim().ifBlank { gateway }, user.trim(), pass) { status = it }
                errors = raw.errors
                if (raw.fritz != null || raw.scans != null) {
                    val next = Vendors.annotate(Merge.apply(inv, raw.fritz, raw.scans, raw.ownIp, System.currentTimeMillis()), oui)
                    inv = next
                    withContext(Dispatchers.IO) { Store.save(app, next) }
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
        viewModelScope.launch(Dispatchers.IO) { Store.save(app, next) }
    }

    /** Wake-on-LAN, only on an explicit tap. Returns a message for the user. */
    suspend fun wake(mac: String): String = Wol.send(app, mac)
}
