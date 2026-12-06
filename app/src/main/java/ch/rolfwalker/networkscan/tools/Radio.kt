package ch.rolfwalker.networkscan.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Wi-Fi scan and live signal of the connected network. */
object Radio {
    class Ap(val ssid: String, val bssid: String, val rssi: Int, val freq: Int, val channel: Int, val band: String, val widthMhz: Int, val security: String, val connected: Boolean)

    /** Android 13+ asks for "nearby Wi-Fi devices"; the scan list is still withheld without the location permission, so both are requested. */
    val permissions: Array<String> get() =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    fun granted(ctx: Context) = permissions.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    /** Without "Standortdienste" on, the system returns an empty list although the permissions are there. */
    fun locationServicesOn(ctx: Context): Boolean = ctx.getSystemService(android.location.LocationManager::class.java)?.isLocationEnabled ?: true
    fun wifiOn(ctx: Context): Boolean = ctx.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled

    fun channel(freq: Int) = when {
        freq == 2484 -> 14
        freq in 2400..2500 -> (freq - 2407) / 5
        freq in 5000..5900 -> (freq - 5000) / 5
        freq in 5925..7125 -> (freq - 5950) / 5
        else -> 0
    }

    fun band(freq: Int) = when { freq < 3000 -> "2,4 GHz"; freq < 5925 -> "5 GHz"; else -> "6 GHz" }

    fun width(code: Int) = when (code) { 0 -> 20; 1 -> 40; 2 -> 80; 3 -> 160; 4 -> 160; 5 -> 320; else -> 20 }

    fun security(cap: String) = when {
        "SAE" in cap && "PSK" in cap -> "WPA2/WPA3"
        "SAE" in cap -> "WPA3"
        "EAP" in cap -> "WPA-Enterprise"
        "PSK" in cap && "WPA2" in cap -> "WPA2"
        "PSK" in cap -> "WPA"
        "OWE" in cap -> "Enhanced Open"
        "WEP" in cap -> "WEP (unsicher)"
        else -> "Offen"
    }

    fun quality(rssi: Int) = when {
        rssi >= -50 -> "Ausgezeichnet"; rssi >= -60 -> "Gut"; rssi >= -70 -> "Brauchbar"; rssi >= -80 -> "Schwach"; else -> "Sehr schwach"
    }

    @SuppressLint("MissingPermission")
    suspend fun scan(ctx: Context): List<Ap> = withContext(Dispatchers.IO) {
        val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION") runCatching { wm.startScan() }   // throttled by the system; the cached list is used then
        delay(2500)
        val connected = @Suppress("DEPRECATION") wm.connectionInfo?.bssid
        val list = try { wm.scanResults } catch (e: SecurityException) { throw java.io.IOException("Android verweigert die WLAN-Liste: ${e.message}") }
        list.map { r -> r.toAp(connected) }.sortedByDescending { it.rssi }
    }

    @Suppress("DEPRECATION")
    private fun ScanResult.toAp(connected: String?): Ap {
        val name = (if (Build.VERSION.SDK_INT >= 33) wifiSsid?.toString()?.trim('"') else SSID).orEmpty().ifBlank { "(verborgen)" }
        return Ap(name, BSSID.orEmpty(), level, frequency, channel(frequency), band(frequency), width(channelWidth), security(capabilities.orEmpty()), BSSID == connected)
    }

    class Link(val rssi: Int, val speedMbit: Int, val freq: Int)

    /** Current link of the connected Wi-Fi (null when not on Wi-Fi). Works without location permission (only SSID/BSSID are hidden). */
    @Suppress("DEPRECATION")
    fun link(ctx: Context): Link? {
        val i = ctx.applicationContext.getSystemService(WifiManager::class.java).connectionInfo ?: return null
        return if (i.rssi <= -120 || i.networkId == -1 && i.rssi == -127) null else Link(i.rssi, i.linkSpeed, i.frequency)
    }
}
