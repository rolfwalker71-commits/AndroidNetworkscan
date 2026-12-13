package ch.rolfwalker.networkscan.ui.tools

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.probe.NetInfo
import ch.rolfwalker.networkscan.tools.Geo
import ch.rolfwalker.networkscan.tools.Net
import ch.rolfwalker.networkscan.tools.rememberGeo
import ch.rolfwalker.networkscan.tools.rememberGeoHost
import ch.rolfwalker.networkscan.tools.Subnet
import ch.rolfwalker.networkscan.tools.TabList
import ch.rolfwalker.networkscan.tools.probeMs
import ch.rolfwalker.networkscan.ui.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Locale

private val GOOD = Status.good
private val WARN = Status.warn
private val BAD = Status.bad

private fun f1(v: Double) = String.format(swiss, "%.1f", v)
fun lightFor(ms: Double?, goodBelow: Double = 40.0, warnBelow: Double = 120.0) = when { ms == null -> BAD; ms < goodBelow -> GOOD; ms < warnBelow -> WARN; else -> BAD }

@Composable
private fun QuickTargets(model: AppModel, current: String, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val gw = remember { NetInfo.snapshot(ctx).gateway?.hostAddress }
    val targets = listOfNotNull(gw?.let { "Router" to it }, "Cloudflare" to "1.1.1.1", "Google DNS" to "8.8.8.8")
    Choices(targets.map { it.first }, targets.indexOfFirst { it.second == current.trim() }, { onPick(targets[it].second) })
}

@Composable
private fun GeoLine(place: Geo.Place?) { if (place != null) Text(place.label, style = MaterialTheme.typography.bodyMedium) }

// ─── Ping ───────────────────────────────────────────────────────────────────────────────────────

@Composable
fun PingTool(model: AppModel) {
    val ctx = LocalContext.current
    val net = remember { NetInfo.snapshot(ctx).network }
    var target by rememberSaveable { mutableStateOf("1.1.1.1") }
    var samples by remember { mutableStateOf<List<Float?>>(emptyList()) }
    var via by remember { mutableStateOf("") }
    val run = rememberRunner()
    val ok = samples.filterNotNull()
    val sent = samples.size
    ToolPage {
        item { LocalNetBanner() }
        item { TargetField(model, target, { target = it }, enabled = !run.running) }
        item { QuickTargets(model, target) { if (!run.running) target = it } }
        item { GeoLine(rememberGeoHost(target.trim().takeIf { run.running || samples.isNotEmpty() }, samples.isEmpty())) }
        item {
            StartStop(run, "Ping starten", enabled = target.isNotBlank()) {
                samples = emptyList()
                run.start {
                    while (true) {
                        val t0 = System.nanoTime()
                        val (ms, how) = probeMs(net, target.trim())
                        via = how
                        samples = samples + ms?.toFloat()
                        delay((1000 - (System.nanoTime() - t0) / 1_000_000).coerceAtLeast(100))
                    }
                }
            }
        }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(samples.lastOrNull()?.let { f1(it.toDouble()) } ?: "–", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
                Text(" ms", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (run.running) Pill("läuft", Modifier.padding(bottom = 6.dp))
            }
            LineChart(listOf(samples.takeLast(60)), listOf(MaterialTheme.colorScheme.primary), window = 60, labelFormat = { "${it.toInt()} ms" })
            if (via.isNotEmpty()) Note("Messung über $via" + if (via != "ICMP") " (ICMP ist hier gesperrt, darum wird ein TCP-Verbindungsaufbau gemessen)" else "")
        } } }
        item {
            val avg = ok.takeIf { it.isNotEmpty() }?.average()
            val jitter = if (ok.size > 1) ok.zipWithNext { a, b -> kotlin.math.abs(a - b).toDouble() }.average() else null
            StatRow(
                "Min" to (ok.minOrNull()?.let { "${f1(it.toDouble())} ms" } ?: "–"),
                "Ø" to (avg?.let { "${f1(it)} ms" } ?: "–"),
                "Max" to (ok.maxOrNull()?.let { "${f1(it.toDouble())} ms" } ?: "–"),
            )
            Spacer(Modifier.height(8.dp))
            StatRow(
                "Gesendet" to "$sent",
                "Verloren" to if (sent == 0) "–" else "${sent - ok.size} (${String.format(swiss, "%.0f", (sent - ok.size) * 100.0 / sent)} %)",
                "Jitter" to (jitter?.let { "${f1(it)} ms" } ?: "–"),
            )
        }
        run.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── Traceroute ─────────────────────────────────────────────────────────────────────────────────

private class HopRow(val ttl: Int, val ip: String?, val ms: Double?, val reached: Boolean)

@Composable
fun TracerouteTool(model: AppModel) {
    var target by rememberSaveable { mutableStateOf("1.1.1.1") }
    var hops by remember { mutableStateOf<List<HopRow>>(emptyList()) }
    var current by remember { mutableIntStateOf(0) }
    val run = rememberRunner()
    ToolPage {
        item { LocalNetBanner() }
        item { TargetField(model, target, { target = it }, "Ziel (IP oder Domain)", !run.running) }
        item { QuickTargets(model, target) { if (!run.running) target = it } }
        item {
            StartStop(run, "Route verfolgen", enabled = target.isNotBlank()) {
                hops = emptyList()
                run.start {
                    var silent = 0
                    for (ttl in 1..30) {
                        current = ttl
                        val r = Net.icmp(target.trim(), 1, ttl)
                        val ip = if (r.reached) r.from ?: target.trim() else r.from
                        hops = hops + HopRow(ttl, ip, if (ip != null) r.ms else null, r.reached)
                        if (r.reached) break
                        silent = if (ip == null) silent + 1 else 0
                        if (silent >= 6) break
                    }
                    current = 0
                }
            }
        }
        if (run.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()) ; Note("Hop $current …") }
        items(hops) { h -> HopLine(h, last = h === hops.last() && !run.running) }
        if (hops.isNotEmpty() && !run.running) item {
            val reached = hops.last().reached
            Note(if (reached) "Ziel nach ${hops.size} Stationen erreicht. «*» heisst: die Station antwortet nicht auf diese Art Anfrage (das ist oft normal)." else "Das Ziel wurde nicht erreicht. Viele Router und Firewalls beantworten solche Anfragen nicht.")
        }
        run.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
    }
}

@Composable
private fun HopLine(h: HopRow, last: Boolean) {
    val dot = when { h.reached -> GOOD; h.ip == null -> MaterialTheme.colorScheme.outline; else -> MaterialTheme.colorScheme.primary }
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(32.dp).fillMaxHeight()) {
            val x = size.width / 2
            drawLine(line, Offset(x, 0f), Offset(x, if (last) size.height / 2 else size.height), 2.dp.toPx())
            drawCircle(dot, 8.dp.toPx(), Offset(x, size.height / 2))
        }
        Column(Modifier.weight(1f)) {
            Text(h.ip ?: "*  keine Antwort", style = MaterialTheme.typography.bodyLarge)
            val kind = h.ip?.let { Subnet.toInt(it)?.let(Subnet::kind) }
            val geo = rememberGeo(h.ip)
            Text("Station ${h.ttl}" + (kind?.let { " · $it" } ?: "") + (geo?.let { " · ${it.label}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(h.ms?.let { "${f1(it)} ms" } ?: "", style = MaterialTheme.typography.titleSmall)
    }
}

// ─── Port scanner ───────────────────────────────────────────────────────────────────────────────

private class OpenPort(val port: Int, val ms: Double)

@Composable
fun PortScanTool(model: AppModel) {
    val ctx = LocalContext.current
    val net = remember { NetInfo.snapshot(ctx).network }
    var target by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var from by rememberSaveable { mutableStateOf("1") }
    var to by rememberSaveable { mutableStateOf("1024") }
    var open by remember { mutableStateOf<List<OpenPort>>(emptyList()) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    val run = rememberRunner()
    val ports: List<Int> = when (mode) {
        0 -> Net.COMMON_PORTS
        1 -> (1..1024).toList()
        else -> { val a = from.toIntOrNull()?.coerceIn(1, 65535) ?: 1; val b = to.toIntOrNull()?.coerceIn(1, 65535) ?: a; (minOf(a, b)..maxOf(a, b)).toList() }
    }
    ToolPage {
        item { LocalNetBanner() }
        item { TargetField(model, target, { target = it }, enabled = !run.running) }
        item { GeoLine(rememberGeoHost(target.trim().takeIf { total > 0 }, total)) }
        item { Choices(listOf("Häufige (${Net.COMMON_PORTS.size})", "1–1024", "Bereich"), mode, { mode = it }, enabled = !run.running) }
        if (mode == 2) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from, { from = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text("von") }, singleLine = true)
                OutlinedTextField(to, { to = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), label = { Text("bis") }, singleLine = true)
            }
        }
        item {
            StartStop(run, "Scan starten", enabled = target.isNotBlank()) {
                open = emptyList(); done = 0; total = ports.size; finished = false
                val host = target.trim(); val list = ports
                run.start {
                    val gate = Semaphore(96)
                    coroutineScope {
                        list.map { p ->
                            async {
                                gate.withPermit {
                                    val r = Net.tcpProbe(net, host, p, 700)
                                    if (r.state == 1) open = (open + OpenPort(p, r.ms)).sortedBy { it.port }
                                    done++
                                }
                            }
                        }.awaitAll()
                    }
                    finished = true
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Radar(run.running, open.map { (it.port * 137 % 360).toFloat() to (0.25f + 0.7f * ((it.port % 97) / 97f)) })
                    if (total > 0) {
                        LinearProgressIndicator(progress = { done.toFloat() / total }, Modifier.fillMaxWidth())
                        Text("$done von $total Ports geprüft · ${open.size} offen", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        items(open) { p ->
            ListItem(
                headlineContent = { Text("Port ${p.port}") },
                supportingContent = { Text(Net.SERVICES[p.port] ?: "unbekannter Dienst") },
                trailingContent = { Text("${f1(p.ms)} ms") },
                leadingContent = { Box(Modifier.size(10.dp).let { it }) { Canvas(Modifier.fillMaxSize()) { drawCircle(GOOD) } } },
            )
        }
        if (finished && open.isEmpty()) item { Note("Keine offenen Ports gefunden. Das Ziel ist aus, hinter einer Firewall oder das lokale Netz ist für die App gesperrt (Banner oben).") }
        item { Note("Nur im eigenen Netz verwenden: Das Prüfen fremder Rechner kann als Angriffsversuch gelten.") }
        run.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── Latency monitor ────────────────────────────────────────────────────────────────────────────

@Composable
fun LatencyTool(model: AppModel) {
    val ctx = LocalContext.current
    val net = remember { NetInfo.snapshot(ctx).network }
    val store = remember { TabList(ctx, "latency") }
    val gateway = remember { NetInfo.snapshot(ctx).gateway?.hostAddress }
    var targets by remember {
        mutableStateOf(store.load(listOfNotNull(gateway?.let { "Router" to it }, "Cloudflare" to "1.1.1.1", "Google DNS" to "8.8.8.8")))
    }
    var history by remember { mutableStateOf<Map<String, List<Float?>>>(emptyMap()) }
    var newHost by rememberSaveable { mutableStateOf("") }
    val run = rememberRunner()
    ToolPage {
        item { LocalNetBanner() }
        item {
            StartStop(run, "Überwachung starten") {
                run.start {
                    while (true) {
                        val t0 = System.nanoTime()
                        val res = coroutineScope { targets.map { (name, host) -> async { host to probeMs(net, host).first } }.awaitAll() }
                        history = history.toMutableMap().also { h -> res.forEach { (host, ms) -> h[host] = (h[host].orEmpty() + ms?.toFloat()).takeLast(40) } }
                        delay((2000 - (System.nanoTime() - t0) / 1_000_000).coerceAtLeast(200))
                    }
                }
            }
        }
        items(targets) { (name, host) ->
            val hist = history[host].orEmpty()
            val last = hist.lastOrNull()
            val seen = hist.isNotEmpty()
            val color by animateColorAsState(if (!seen) MaterialTheme.colorScheme.outline else lightFor(last?.toDouble()), label = "light")
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Canvas(Modifier.size(16.dp)) { drawCircle(color) }
                    Column(Modifier.weight(1.2f)) {
                        Text(name, style = MaterialTheme.typography.titleSmall)
                        val geo = rememberGeoHost(host)
                        Text(host + (geo?.let { " · ${it.flag}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SparkLine(hist, color, Modifier.weight(1f).height(36.dp))
                    Text(if (!seen) "–" else last?.let { "${f1(it.toDouble())} ms" } ?: "keine Antwort", Modifier.widthIn(min = 64.dp), style = MaterialTheme.typography.titleSmall)
                    IconButton(onClick = { targets = targets.filter { it.second != host }; store.save(targets) }, enabled = !run.running) {
                        Icon(Glyph.trash, contentDescription = "Entfernen")
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { TargetField(model, newHost, { newHost = it }, "Ziel hinzufügen", !run.running) }
                FilledTonalIconButton(onClick = {
                    val h = newHost.trim()
                    if (h.isNotEmpty() && targets.none { it.second == h }) { targets = targets + ((model.inv.devices.firstOrNull { it.ip == h }?.displayName ?: h) to h); store.save(targets); newHost = "" }
                }, enabled = newHost.isNotBlank() && !run.running) { Icon(Glyph.add, contentDescription = "Hinzufügen") }
            }
        }
        item { Note("Ampel: grün unter 40 ms, gelb unter 120 ms, rot darüber oder keine Antwort. Gemessen alle 2 Sekunden, solange der Bildschirm offen ist.") }
        run.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
    }
}
