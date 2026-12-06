package ch.rolfwalker.networkscan.tools

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Country of a public address (for the flag next to ping targets, DNS answers and route stations). Asks ipwho.is,
 * which sees the address that is looked up; private addresses never leave the phone. Can be switched off in the tools overview.
 */
object Geo {
    class Place(val code: String) {
        val flag: String get() = flagOf(code)
        val country: String get() = Locale("", code).getDisplayCountry(Locale.GERMAN).ifBlank { code }
        val label: String get() = "$flag $country"
    }

    var enabled by mutableStateOf(true)
        private set
    private var loaded = false
    private val cache = ConcurrentHashMap<String, Any>()   // ip -> Place or NONE
    private val NONE = Any()

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        enabled = ctx.getSharedPreferences("geo", Context.MODE_PRIVATE).getBoolean("on", true)
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences("geo", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
    }

    fun flagOf(code: String): String {
        val c = code.uppercase()
        if (c.length != 2 || c.any { it !in 'A'..'Z' }) return ""
        return String(Character.toChars(0x1F1E6 + (c[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (c[1] - 'A')))
    }

    private fun isPublic(ip: String): Boolean {
        if (':' in ip) return !(ip.startsWith("fe80", true) || ip.startsWith("fc", true) || ip.startsWith("fd", true) || ip == "::1")
        val v = Subnet.toInt(ip) ?: return false
        return Subnet.kind(v) == "Öffentlich"
    }

    suspend fun lookup(ip: String): Place? {
        if (!enabled || !isPublic(ip)) return null
        cache[ip]?.let { return it as? Place }
        val r = try {
            val o = Web.getJson("https://ipwho.is/$ip?fields=success,country_code")
            if (o["success"].str() == "false") null else o["country_code"].str()?.takeIf { it.length == 2 }?.let { Place(it) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { return null }
        cache[ip] = r ?: NONE
        return r
    }

    /** Resolves a host name first (IP literals pass through). */
    suspend fun lookupHost(host: String): Place? {
        if (!enabled) return null
        val h = host.trim().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore(':').ifBlank { return null }
        val ip = if (Subnet.toInt(h) != null) h else withContext(Dispatchers.IO) { runCatching { InetAddress.getByName(h).hostAddress }.getOrNull() } ?: return null
        return lookup(ip)
    }
}

@Composable
fun rememberGeo(ip: String?): Geo.Place? {
    var p by remember(ip) { mutableStateOf<Geo.Place?>(null) }
    LaunchedEffect(ip, Geo.enabled) { p = if (ip.isNullOrBlank()) null else Geo.lookup(ip) }
    return p
}

@Composable
fun rememberGeoHost(host: String?, key: Any? = null): Geo.Place? {
    var p by remember(host, key) { mutableStateOf<Geo.Place?>(null) }
    LaunchedEffect(host, key, Geo.enabled) { p = if (host.isNullOrBlank()) null else Geo.lookupHost(host) }
    return p
}
