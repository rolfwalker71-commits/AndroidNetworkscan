package ch.rolfwalker.networkscan.inventory

import android.content.Context
import ch.rolfwalker.networkscan.CrashLog
import ch.rolfwalker.networkscan.probe.FritzProbe
import ch.rolfwalker.networkscan.probe.MdnsProbe
import ch.rolfwalker.networkscan.probe.NetInfo
import ch.rolfwalker.networkscan.probe.SweepProbe
import kotlinx.coroutines.CancellationException

class RawScan(val fritz: FritzData?, val scans: List<ScanInfo>?, val ownIp: String?, val errors: List<String>)

/** One manual scan: router list first, then sweep, then mDNS (one after the other: the mDNS stack is sensitive). */
object ScanEngine {
    suspend fun run(ctx: Context, useRouter: Boolean, host: String, user: String, pass: String, progress: (String) -> Unit): RawScan {
        val errors = mutableListOf<String>()
        val snap = NetInfo.snapshot(ctx)
        var fritz: FritzData? = null
        if (useRouter) {
            progress("Fritz!Box abfragen …")
            try {
                fritz = FritzProbe.fetch(ctx, snap.network, host, user, pass)
                errors += fritz.notes
            } catch (e: CancellationException) { throw e }
            catch (e: Throwable) { errors += "Fritz!Box: ${e.message ?: e.javaClass.simpleName}" }
        }

        val sweep = try {
            progress("Netz absuchen …"); CrashLog.crumb("Inventar: Sweep")
            SweepProbe.scan(snap) {}
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) { errors += "Sweep: ${e.message ?: e.javaClass.simpleName}"; null }

        val mdns = try {
            progress("Dienste suchen (mDNS) …"); CrashLog.crumb("Inventar: mDNS")
            MdnsProbe.scan(ctx) {}
        } catch (e: CancellationException) { throw e }
        catch (e: Throwable) { errors += "mDNS: ${e.message ?: e.javaClass.simpleName}"; null }

        val scans = if (sweep == null && mdns == null) null else {
            val ips = (sweep.orEmpty().map { it.ip } + mdns.orEmpty().flatMap { it.ips }).toSet()
            ips.map { ip ->
                val hit = sweep?.firstOrNull { it.ip == ip }
                val svc = mdns.orEmpty().filter { ip in it.ips }
                ScanInfo(
                    ip = ip,
                    ports = hit?.open.orEmpty(),
                    reverseName = hit?.name,
                    services = svc.map { "${it.name} · ${it.type}" }.distinct(),
                    mdnsName = svc.groupBy { it.name }.maxByOrNull { it.value.size }?.key,
                )
            }
        }
        return RawScan(fritz, scans, snap.ip?.hostAddress, errors)
    }
}
