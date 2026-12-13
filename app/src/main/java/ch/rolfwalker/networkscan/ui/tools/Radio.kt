package ch.rolfwalker.networkscan.ui.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.probe.NetInfo
import ch.rolfwalker.networkscan.tools.Certs
import ch.rolfwalker.networkscan.tools.rememberGeoHost
import ch.rolfwalker.networkscan.tools.HttpCheck
import ch.rolfwalker.networkscan.tools.Radio
import ch.rolfwalker.networkscan.ui.*
import kotlinx.coroutines.delay

private val GOOD = Status.good
private val WARN = Status.warn
private val BAD = Status.bad
// muted, but still distinguishable in the channel chart
private val PALETTE = listOf(Color(0xFF3F8F86), Color(0xFFC9805A), Color(0xFF6C86B0), Color(0xFF8E7AA8), Color(0xFFB99A4A), Color(0xFF5E9E6E), Color(0xFFB56E84), Color(0xFF7D8F96))
private fun f1(v: Double) = String.format(swiss, "%.1f", v)
private fun rssiColor(r: Int) = when { r >= -60 -> GOOD; r >= -75 -> WARN; else -> BAD }

// ─── Wi-Fi analysis ─────────────────────────────────────────────────────────────────────────────

@Composable
fun WifiTool(model: AppModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Radio.granted(ctx)) }
    var aps by remember { mutableStateOf<List<Radio.Ap>>(emptyList()) }
    var band by rememberSaveable { mutableStateOf("2,4 GHz") }
    var scanned by remember { mutableStateOf(false) }
    val run = rememberRunner()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = Radio.granted(ctx) }
    val inBand = aps.filter { it.band == band }
    ToolPage {
        if (!granted) item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Berechtigung nötig", style = MaterialTheme.typography.titleMedium)
                    Text("Für die Liste der WLAN-Netze in der Nähe verlangt Android die Berechtigungen «Geräte in der Nähe» und «Standort». Die App liest oder speichert keinen Standort; Android macht das zur Bedingung für die Liste.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { ask.launch(Radio.permissions) }) { Text("Erlauben") }
                }
            }
        }
        item {
            StartStop(run, "WLAN-Netze suchen", enabled = granted) {
                run.start { aps = Radio.scan(ctx); scanned = true }
            }
        }
        if (run.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Note("Suche läuft …") }
        if (scanned) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val bands = listOf("2,4 GHz", "5 GHz", "6 GHz")
                    Choices(bands.map { b -> "$b (${aps.count { it.band == b }})" }, bands.indexOf(band), { band = bands[it] })
                }
            }
            if (inBand.isNotEmpty()) {
                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { ChannelChart(inBand, band); suggestion(inBand, band)?.let { Note(it) } } } }
            }
            items(inBand) { a ->
                ListItem(
                    headlineContent = { Text(a.ssid + if (a.connected) "  · verbunden" else "") },
                    supportingContent = { Text("Kanal ${a.channel} · ${a.widthMhz} MHz · ${a.security}") },
                    trailingContent = { Column(horizontalAlignment = Alignment.End) { Text("${a.rssi} dBm", color = rssiColor(a.rssi)); Text(Radio.quality(a.rssi), style = MaterialTheme.typography.labelSmall) } },
                )
            }
            if (aps.isEmpty()) item {
                val why = when {
                    !Radio.wifiOn(ctx) -> "WLAN ist ausgeschaltet."
                    !Radio.locationServicesOn(ctx) -> "Die Standortdienste sind ausgeschaltet. Android liefert die WLAN-Liste nur, wenn «Standort» in den Schnelleinstellungen an ist."
                    else -> "Android hat keine Netze geliefert (Suche gedrosselt oder Berechtigung fehlt). In 30 Sekunden nochmals versuchen."
                }
                Note(why)
            } else if (inBand.isEmpty()) item { Note("Keine Netze im $band-Band gefunden.") }
        }
        item { Note("Android erlaubt nur wenige Suchläufe pro Zeit; bei zu häufigem Tippen zeigt das System die letzte Liste.") }
        run.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
    }
}

/** For 2.4 GHz only 1, 6 and 11 do not overlap: names the least crowded of them. */
private fun suggestion(aps: List<Radio.Ap>, band: String): String? {
    if (band != "2,4 GHz") return null
    val load = listOf(1, 6, 11).associateWith { c -> aps.filter { kotlin.math.abs(it.channel - c) <= 2 }.sumOf { (100 + it.rssi).coerceAtLeast(1) } }
    val best = load.minByOrNull { it.value }!!.key
    return "Am wenigsten belegt ist Kanal $best (nur 1, 6 und 11 überlappen sich nicht)."
}

@Composable
private fun ChannelChart(aps: List<Radio.Ap>, band: String) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val (lo, hi, ticks) = when (band) {
        "2,4 GHz" -> Triple(2402, 2482, (1..13).map { 2407 + it * 5 to "$it" })
        "5 GHz" -> Triple(5160, 5900, listOf(36, 52, 100, 116, 132, 149, 165).map { 5000 + it * 5 to "$it" })
        else -> Triple(5945, 7125, listOf(1, 49, 97, 145, 193, 233).map { 5950 + it * 5 to "$it" })
    }
    Canvas(Modifier.fillMaxWidth().height(170.dp)) {
        val padB = 18.dp.toPx(); val h = size.height - padB
        fun x(f: Int) = (f - lo).toFloat() / (hi - lo) * size.width
        fun y(rssi: Int) = h - ((rssi + 100f) / 70f).coerceIn(0.02f, 1f) * h
        listOf(-90, -70, -50).forEach { drawLine(grid, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx()) }
        ticks.forEach { (f, t) ->
            val m = measurer.measure(t, label); drawText(m, topLeft = Offset((x(f) - m.size.width / 2f).coerceIn(0f, size.width - m.size.width), h + 2.dp.toPx()))
        }
        aps.forEachIndexed { i, a ->
            val c = PALETTE[i % PALETTE.size]
            val half = (if (band == "2,4 GHz") 11 else a.widthMhz / 2).toFloat()
            val x0 = x((a.freq - half).toInt()); val x1 = x((a.freq + half).toInt()); val top = y(a.rssi)
            val p = Path().apply { moveTo(x0, h); cubicTo(x0 + (x1 - x0) * 0.2f, top, x1 - (x1 - x0) * 0.2f, top, x1, h) }
            drawPath(p, c.copy(alpha = if (a.connected) 0.45f else 0.22f))
            drawPath(p, c, style = Stroke(if (a.connected) 3.dp.toPx() else 1.5.dp.toPx()))
            val m = measurer.measure(a.ssid.take(14), label.copy(color = c))
            drawText(m, topLeft = Offset(((x0 + x1) / 2 - m.size.width / 2f).coerceIn(0f, size.width - m.size.width), (top - m.size.height).coerceAtLeast(0f)))
        }
    }
}

// ─── Signal meter ───────────────────────────────────────────────────────────────────────────────

@Composable
fun SignalTool(model: AppModel) {
    val ctx = LocalContext.current
    var series by remember { mutableStateOf<List<Float?>>(emptyList()) }
    var link by remember { mutableStateOf<Radio.Link?>(null) }
    val run = rememberRunner()
    val rssi = link?.rssi
    ToolPage {
        item { Note("Starte die Messung und gehe mit dem Handy durchs Haus: So findest du Funklöcher und den besten Platz für den Router oder einen Mesh-Repeater.") }
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Gauge((rssi ?: -100).toFloat(), -100f, -30f, rssi?.let { "$it" } ?: "–", rssi?.let { "dBm · ${Radio.quality(it)}" } ?: "dBm", Modifier.size(260.dp))
            }
        }
        item { StartStop(run, "Messung starten") {
            series = emptyList()
            run.start { while (true) { link = Radio.link(ctx); series = (series + link?.rssi?.toFloat()).takeLast(90); delay(500) } }
        } }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            LineChart(listOf(series), listOf(MaterialTheme.colorScheme.primary), minY = -100f, maxY = -30f, window = 90, fill = false, labelFormat = { "${it.toInt()}" })
        } } }
        link?.let { l -> item { StatRow("Verbindung" to "${l.speedMbit} Mbit/s", "Frequenz" to "${l.freq} MHz", "Kanal" to "${Radio.channel(l.freq)}") } }
        if (run.running && link == null) item { Note("Kein WLAN verbunden. Verbinde das Handy mit dem WLAN, das du messen willst.") }
    }
}

// ─── TLS certificate ────────────────────────────────────────────────────────────────────────────

@Composable
fun TlsTool(model: AppModel) {
    val ctx = LocalContext.current
    val net = remember { NetInfo.snapshot(ctx).network }
    var input by rememberSaveable { mutableStateOf("") }
    var res by remember { mutableStateOf<Certs.Result?>(null) }
    val run = rememberRunner()
    ToolPage {
        item { OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), label = { Text("Host oder Host:Port (Standard 443)") }, singleLine = true) }
        item { StartStop(run, "Zertifikat prüfen", enabled = input.isNotBlank()) {
            res = null
            val t = input.trim().removePrefix("https://").substringBefore('/')
            val host = t.substringBeforeLast(':', t).ifBlank { t }
            val port = if (':' in t) t.substringAfterLast(':').toIntOrNull() ?: 443 else 443
            run.start { res = Certs.check(net, host, port) }
        } }
        if (run.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        res?.let { r ->
            item {
                val good = r.trusted && r.hostOk && r.chain.firstOrNull()?.let { it.daysLeft >= 0 } == true
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (good) GOOD.copy(alpha = 0.18f) else BAD.copy(alpha = 0.18f))) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (good) "Zertifikat in Ordnung" else "Problem mit dem Zertifikat", style = MaterialTheme.typography.titleMedium)
                        Text(r.trustNote)
                        if (!r.hostOk) Text("Das Zertifikat gilt nicht für «${r.host}».")
                        Text("${r.protocol} · ${r.cipher} · Handshake ${f1(r.ms)} ms", style = MaterialTheme.typography.bodySmall)
                        rememberGeoHost(r.host)?.let { Text("Server: ${it.label}", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            items(r.chain.size) { i ->
                val c = r.chain[i]
                val d = c.daysLeft
                val col = when { d < 0 -> BAD; d < 14 -> BAD; d < 30 -> WARN; else -> GOOD }
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text((if (i == 0) "Serverzertifikat" else "Zwischen-/Stammzertifikat $i"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(c.cn, style = MaterialTheme.typography.titleMedium)
                    Text("Aussteller: ${c.issuerCn}")
                    Text("Gültig ${Certs.fmt(c.from)} bis ${Certs.fmt(c.to)}")
                    Text(if (d < 0) "Seit ${-d} Tagen abgelaufen" else "Noch $d Tage gültig", color = col, style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(progress = { (d / 398f).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = col)
                    Text("${c.key} · ${c.sigAlg}", style = MaterialTheme.typography.bodySmall)
                    if (c.san.isNotEmpty()) Text("Gilt für: " + c.san.take(8).joinToString(", ") + if (c.san.size > 8) " … (+${c.san.size - 8})" else "", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                } }
            }
        }
        run.error?.let { e -> item { Text("Keine TLS-Verbindung: $e", color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── HTTP check ─────────────────────────────────────────────────────────────────────────────────

private val SECURITY_HEADERS = listOf("strict-transport-security" to "HSTS", "content-security-policy" to "CSP", "x-frame-options" to "X-Frame-Options", "x-content-type-options" to "nosniff", "referrer-policy" to "Referrer-Policy")

@Composable
fun HttpTool(model: AppModel) {
    var url by rememberSaveable { mutableStateOf("") }
    var head by rememberSaveable { mutableStateOf(false) }
    var lenient by rememberSaveable { mutableStateOf(false) }
    var res by remember { mutableStateOf<HttpCheck.Result?>(null) }
    val run = rememberRunner()
    ToolPage {
        item { OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Adresse (https:// ist Standard)") }, singleLine = true) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!head, { head = false }, label = { Text("GET") }); FilterChip(head, { head = true }, label = { Text("HEAD") })
                Spacer(Modifier.weight(1f))
                Text("Zertifikat nicht prüfen", style = MaterialTheme.typography.bodySmall); Switch(lenient, { lenient = it })
            }
        }
        item { StartStop(run, "Prüfen", enabled = url.isNotBlank()) { res = null; run.start { res = HttpCheck.check(url, if (head) "HEAD" else "GET", lenient) } } }
        if (run.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        res?.let { r ->
            r.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
            item { rememberGeoHost(r.hops.firstOrNull()?.url)?.let { Text("Server: ${it.label}") } }
            items(r.hops) { h ->
                val col = when (h.code) { in 200..299 -> GOOD; in 300..399 -> WARN; else -> BAD }
                ListItem(
                    overlineContent = { Text("${f1(h.ms)} ms") },
                    headlineContent = { Text("${h.code} ${h.message}", color = col) },
                    supportingContent = { Text(h.url + (h.location?.let { "\n→ $it" } ?: "")) },
                )
            }
            r.phases?.let { p ->
                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Zeitverteilung der letzten Anfrage (${r.protocol}, ${r.bytes} Bytes)", style = MaterialTheme.typography.titleSmall)
                    PhaseBar(listOf("DNS" to p.dns, "Verbindung" to p.connect, "TLS" to p.tls, "Wartezeit" to p.wait, "Rest" to (p.total - p.dns - p.connect - p.tls - p.wait).coerceAtLeast(0.0)))
                } } }
            }
            if (r.headers.isNotEmpty()) {
                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Sicherheits-Header", style = MaterialTheme.typography.titleSmall)
                    val have = r.headers.map { it.first.lowercase() }.toSet()
                    SECURITY_HEADERS.forEach { (k, n) -> Text((if (k in have) "✓ " else "✗ ") + n, color = if (k in have) GOOD else MaterialTheme.colorScheme.onSurfaceVariant) }
                } } }
                item { Text("Antwort-Header", style = MaterialTheme.typography.titleSmall) }
                items(r.headers) { (k, v) -> Column { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary); Text(v.take(200), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) } }
            }
        }
    }
}

@Composable
private fun PhaseBar(parts: List<Pair<String, Double>>) {
    val total = parts.sumOf { it.second }.coerceAtLeast(0.001)
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        var x = 0f
        parts.forEachIndexed { i, (_, v) -> val w = (v / total).toFloat() * size.width; drawRect(PALETTE[i % PALETTE.size], Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height)); x += w }
    }
    Column {
        parts.forEachIndexed { i, (n, v) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Canvas(Modifier.size(10.dp)) { drawCircle(PALETTE[i % PALETTE.size]) }
                Text("$n: ${f1(v)} ms", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
