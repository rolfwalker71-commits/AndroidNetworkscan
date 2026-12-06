package ch.rolfwalker.networkscan.probe

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import ch.rolfwalker.networkscan.CrashLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor


/**
 * mDNS / DNS-SD via NsdManager. The system limits concurrent listeners per app (about 10), so service types are
 * browsed in small chunks and resolved with at most 4 parallel callbacks.
 */
object MdnsProbe {
    private val TYPES = listOf(
        "_http._tcp", "_https._tcp", "_ipp._tcp", "_printer._tcp", "_airplay._tcp", "_raop._tcp", "_googlecast._tcp",
        "_smb._tcp", "_workstation._tcp", "_ssh._tcp", "_hap._tcp", "_spotify-connect._tcp", "_companion-link._tcp",
        "_device-info._tcp", "_sonos._tcp", "_matter._tcp", "_androidtvremote2._tcp", "_nfs._tcp", "_hue._tcp", "_esphomelib._tcp",
    )
    private const val CHUNK = 4
    private const val BROWSE_MS = 3000L
    private const val PERMISSION_DENIED = 7   // NsdManager.FAILURE_PERMISSION_DENIED (newer than our compile-time constants)

    data class MdnsService(val name: String, val type: String, val ips: List<String>, val port: Int, val txt: String)

    suspend fun run(ctx: Context, log: Log): Set<String> = scan(ctx, log).flatMap { it.ips }.toSet()

    suspend fun scan(ctx: Context, log: Log): List<MdnsService> = coroutineScope {
        val nsd = ctx.getSystemService(NsdManager::class.java)
        val slots = Semaphore(4)
        val found = ConcurrentHashMap<String, MdnsService>()
        val seen = ConcurrentHashMap.newKeySet<String>()
        val resolves = java.util.Collections.synchronizedList(mutableListOf<Job>())
        val failures = ConcurrentHashMap<Int, Int>()
        val scope = this
        try {
            for (chunk in TYPES.chunked(CHUNK)) {
                val stopped = chunk.map { CompletableDeferred<Unit>() }
                val listeners = chunk.mapIndexed { i, type ->
                    object : NsdManager.DiscoveryListener {
                        override fun onDiscoveryStarted(serviceType: String) {}
                        override fun onServiceFound(info: NsdServiceInfo) {
                            try {
                                if (!seen.add("${info.serviceName}|${info.serviceType}")) return
                                CrashLog.crumb("mDNS gefunden: ${info.serviceName} ${info.serviceType}")
                                resolves += scope.launch {
                                    try { resolve(nsd, info, slots)?.let { found["${it.name}|${it.type}"] = it } }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: Throwable) { CrashLog.crumb("mDNS Auflösung fehlgeschlagen: ${e.javaClass.simpleName}: ${e.message}") }
                                }
                            } catch (e: Throwable) {
                                CrashLog.crumb("mDNS onServiceFound: ${e.javaClass.simpleName}: ${e.message}")
                            }
                        }
                        override fun onServiceLost(info: NsdServiceInfo) {}
                        override fun onDiscoveryStopped(serviceType: String) { stopped[i].complete(Unit) }
                        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                            CrashLog.crumb("mDNS $type Start fehlgeschlagen, Code $errorCode")
                            failures.merge(errorCode, 1, Int::plus)
                            stopped[i].complete(Unit)
                        }
                        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { stopped[i].complete(Unit) }
                    }
                }
                CrashLog.crumb("mDNS Gruppe ${chunk.joinToString()} starten")
                chunk.forEachIndexed { i, t ->
                    try { nsd.discoverServices(t, NsdManager.PROTOCOL_DNS_SD, listeners[i]) } catch (e: Throwable) {
                        if (e is CancellationException) throw e
                        log("  $t: ${e.javaClass.simpleName}: ${e.message}"); stopped[i].complete(Unit)
                    }
                }
                delay(300)
                if (failures.containsKey(PERMISSION_DENIED)) break   // every further search would be refused as well
                delay(BROWSE_MS - 300)
                listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
                withTimeoutOrNull(1500) { stopped.forEach { it.await() } }
            }
        } finally {
            // wait for outstanding resolves (each ends after at most 3 s) before reading the results
            resolves.toList().forEach { it.join() }
        }
        val all = found.values.sortedWith(compareBy({ it.ips.firstOrNull()?.let(::ipKey) ?: Long.MAX_VALUE }, { it.name.lowercase() }))
        val ips = all.flatMap { it.ips }.toSet()
        failures.forEach { (code, n) ->
            log("$n Suche(n) abgelehnt: Code $code" + if (code == PERMISSION_DENIED) " = FAILURE_PERMISSION_DENIED (Zugriff aufs lokale Netz fehlt)" else "")
        }
        log("${seen.size} Dienste gefunden, ${all.size} aufgelöst, ${ips.size} Geräte")
        if (seen.size > all.size) log("  (nicht aufgelöste Dienste: Zeitüberschreitung oder nur IPv6)")
        all.forEach { log("  ${(it.ips.firstOrNull() ?: "?").padEnd(15)} ${it.name} · ${it.type}:${it.port}${if (it.txt.isNotEmpty()) " · ${it.txt}" else ""}") }
        all
    }

    /** Callbacks only complete a deferred and run inline on the framework thread, so nothing can be rejected or thrown late. */
    private val DIRECT = Executor { it.run() }

    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo, slots: Semaphore): MdnsService? = slots.withPermit {
        val result = CompletableDeferred<MdnsService?>()
        val cb = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                CrashLog.crumb("mDNS Auflösung abgelehnt, Code $errorCode")
                result.complete(null)
            }
            override fun onServiceUpdated(s: NsdServiceInfo) {
                try {
                    val v4 = s.hostAddresses.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
                    if (v4.isEmpty()) return
                    val txt = s.attributes.entries.joinToString(" ") { e ->
                        "${e.key}=${e.value?.toString(Charsets.UTF_8)?.take(40).orEmpty()}"
                    }.take(140)
                    result.complete(MdnsService(s.serviceName, s.serviceType.trim('.').substringBefore(".local"), v4, s.port, txt))
                } catch (e: Throwable) {
                    CrashLog.crumb("mDNS onServiceUpdated: ${e.javaClass.simpleName}: ${e.message}")
                    result.complete(null)
                }
            }
            override fun onServiceLost() { result.complete(null) }
            override fun onServiceInfoCallbackUnregistered() {}
        }
        try {
            nsd.registerServiceInfoCallback(info, DIRECT, cb)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            CrashLog.crumb("mDNS registerServiceInfoCallback: ${e.javaClass.simpleName}: ${e.message}")
            return@withPermit null
        }
        try {
            withTimeoutOrNull(3000) { result.await() }
        } finally {
            runCatching { nsd.unregisterServiceInfoCallback(cb) }
        }
    }
}
