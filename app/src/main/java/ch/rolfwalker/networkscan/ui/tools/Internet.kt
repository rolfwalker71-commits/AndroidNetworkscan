package ch.rolfwalker.networkscan.ui.tools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.probe.NetInfo
import ch.rolfwalker.networkscan.tools.DnsWire
import ch.rolfwalker.networkscan.tools.Geo
import ch.rolfwalker.networkscan.tools.rememberGeo
import ch.rolfwalker.networkscan.tools.PublicIp
import ch.rolfwalker.networkscan.tools.Rdap
import ch.rolfwalker.networkscan.tools.Speed
import ch.rolfwalker.networkscan.ui.*

private fun f1(v: Double) = String.format(swiss, "%.1f", v)

// ─── DNS ────────────────────────────────────────────────────────────────────────────────────────

private class DnsLine(val type: String, val name: String, val ttl: Long, val data: String, val ms: Double)

@Composable
fun DnsTool(model: AppModel) {
    val ctx = LocalContext.current
    val snap = remember { NetInfo.snapshot(ctx) }
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("A") }
    var lines by remember { mutableStateOf<List<DnsLine>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    val run = rememberRunner()
    ToolPage {
        item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Domain oder IP") }, singleLine = true) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (DnsWire.TYPES.keys.take(5) + "Alle").forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t) }) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DnsWire.TYPES.keys.drop(5).forEach { t -> FilterChip(type == t, { type = t }, label = { Text(t) }) }
            }
        }
        item {
            StartStop(run, "Abfragen", enabled = name.isNotBlank()) {
                lines = emptyList(); status = ""
                run.start {
                    var q = name.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')
                    val rev = DnsWire.reverseName(q)
                    val types = when { rev != null -> listOf("PTR"); type == "Alle" -> listOf("A", "AAAA", "MX", "TXT", "NS"); else -> listOf(type) }
                    if (rev != null) q = rev
                    val stat = mutableListOf<String>()
                    for (t in types) {
                        val r = DnsWire.query(snap.network, q, DnsWire.TYPES.getValue(t))
                        stat += "$t: ${r.reply.rcodeText} in ${f1(r.ms)} ms"
                        lines = lines + r.reply.answers.map { DnsLine(it.type, it.name, it.ttl, it.data, r.ms) }
                        status = stat.joinToString("\n")
                    }
                }
            }
        }
        if (status.isNotEmpty()) item { Note(status) }
        items(lines) { l ->
            val geo = rememberGeo(l.data.takeIf { l.type == "A" || l.type == "AAAA" })
            ListItem(
                overlineContent = { Text("${l.type} · TTL ${l.ttl} s" + (geo?.let { " · ${it.label}" } ?: "")) },
                headlineContent = { Text(l.data, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) },
                supportingContent = { Text(l.name) },
            )
        }
        item { Note("Fragt den DNS-Server des aktuellen Netzes (${snap.dns.joinToString().ifBlank { "System" }}). Bei aktivem «Privates DNS» geht die Abfrage verschlüsselt an den dort eingestellten Anbieter.") }
        run.error?.let { e -> item { Text("Abfrage fehlgeschlagen: $e", color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── WHOIS / RDAP ───────────────────────────────────────────────────────────────────────────────

@Composable
fun WhoisTool(model: AppModel) {
    var q by rememberSaveable { mutableStateOf("") }
    var res by remember { mutableStateOf<Rdap.Result?>(null) }
    val run = rememberRunner()
    ToolPage {
        item { OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), label = { Text("Domain oder öffentliche IP") }, singleLine = true) }
        item { StartStop(run, "Nachschlagen", enabled = q.isNotBlank()) { res = null; run.start { res = Rdap.lookup(q) } } }
        if (run.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        res?.let { r ->
            item { Text(r.title, style = MaterialTheme.typography.titleLarge) }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                r.rows.forEach { (k, v) -> Column { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v) } }
            } } }
        }
        item { Note("Datenschutz: Die Anfrage geht an die zuständige Registrierungsstelle (bei Endungen wie .com und bei IPs über rdap.org). Diese sieht, wonach gefragt wird. Private IP-Adressen (192.168.x.x) sind dort nicht verzeichnet.") }
        run.error?.let { e -> item { Text("Nicht gefunden oder nicht erreichbar: $e", color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── Public IP ──────────────────────────────────────────────────────────────────────────────────

@Composable
fun PublicIpTool(model: AppModel) {
    val ctx = LocalContext.current
    val snap = remember { NetInfo.snapshot(ctx) }
    var info by remember { mutableStateOf<PublicIp.Info?>(null) }
    val run = rememberRunner()
    ToolPage {
        item { Note("Für die Abfrage gehen Anfragen an ipify.org (Adressen) und ipwho.is (Anbieter, Land). Diese Dienste sehen deine öffentliche Adresse, wie jede Website, die du besuchst. Es wird nichts im Hintergrund abgefragt.") }
        item { StartStop(run, "Öffentliche IP abfragen") { info = null; run.start { info = PublicIp.lookup() } } }
        if (run.running) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        info?.let { i ->
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (i.code.isNotBlank()) Text(Geo.flagOf(i.code), style = MaterialTheme.typography.displayMedium)
                Text("IPv4", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(i.ip4 ?: "nicht vorhanden", style = if (i.ip4 != null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(12.dp))
                Text("IPv6", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(i.ip6 ?: "nicht vorhanden", style = if (i.ip6 != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            } } }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Anbieter" to i.isp, "Organisation" to i.org, "Netz (ASN)" to i.asn, "Land" to (if (i.code.length == 2) Geo.Place(i.code).label else i.country), "Region / Ort" to listOf(i.region, i.city).filter { it.isNotBlank() }.joinToString(", "), "Domain" to i.domain)
                    .filter { it.second.isNotBlank() }
                    .forEach { (k, v) -> Column { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v) } }
            } } }
            item {
                val local = snap.ip?.hostAddress
                Note("Lokale Adresse: ${local ?: "?"}, Router: ${snap.gateway?.hostAddress ?: "?"}. " +
                    "Die Ortsangabe ist die des Anbieters und kann einige Kilometer danebenliegen.")
            }
        }
        run.error?.let { e -> item { Text("Fehlgeschlagen: $e", color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── Speed test ─────────────────────────────────────────────────────────────────────────────────

@Composable
fun SpeedTool(model: AppModel) {
    val ctx = LocalContext.current
    var phase by remember { mutableStateOf("") }
    var live by remember { mutableDoubleStateOf(0.0) }
    var ping by remember { mutableStateOf<Speed.Latency?>(null) }
    var down by remember { mutableStateOf<Double?>(null) }
    var up by remember { mutableStateOf<Double?>(null) }
    var curve by remember { mutableStateOf<List<Float?>>(emptyList()) }
    var hist by remember { mutableStateOf(Speed.history(ctx)) }
    val run = rememberRunner()
    ToolPage {
        item { Note("Misst gegen speed.cloudflare.com (Cloudflare sieht deine öffentliche Adresse). Es werden dabei einige hundert MB übertragen, im Mobilfunk also nur mit Bedacht starten.") }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val max = niceMax(maxOf(100.0, live * 1.2, (down ?: 0.0) * 1.2, (up ?: 0.0) * 1.2).toFloat())
                    Gauge(live.toFloat(), 0f, max, if (run.running || live > 0) f1(live) else "–", if (phase.isNotEmpty()) "Mbit/s · $phase" else "Mbit/s", Modifier.size(220.dp), low = MaterialTheme.colorScheme.tertiary, mid = MaterialTheme.colorScheme.primary, high = MaterialTheme.colorScheme.primary)
                    LineChart(listOf(curve), listOf(MaterialTheme.colorScheme.primary), Modifier.fillMaxWidth().height(90.dp), window = 40, labelFormat = { "${it.toInt()}" })
                }
            }
        }
        item {
            StartStop(run, "Test starten") {
                down = null; up = null; ping = null; curve = emptyList(); live = 0.0
                run.start {
                    phase = "Latenz"; ping = Speed.latency()
                    phase = "Download"; curve = emptyList()
                    down = Speed.download { live = it; curve = (curve + it.toFloat()).takeLast(40) }
                    live = down ?: 0.0
                    phase = "Upload"; curve = emptyList()
                    up = Speed.upload { live = it; curve = (curve + it.toFloat()).takeLast(40) }
                    live = up ?: 0.0
                    phase = "fertig"
                    Speed.save(ctx, Speed.Entry(System.currentTimeMillis(), down ?: 0.0, up ?: 0.0, ping?.avg ?: 0.0))
                    hist = Speed.history(ctx)
                }
            }
        }
        item { StatRow("Download" to (down?.let { "${f1(it)} Mbit/s" } ?: "–"), "Upload" to (up?.let { "${f1(it)} Mbit/s" } ?: "–")) }
        item { StatRow("Latenz" to (ping?.let { "${f1(it.avg)} ms" } ?: "–"), "Jitter" to (ping?.let { "${f1(it.jitter)} ms" } ?: "–")) }
        if (hist.isNotEmpty()) {
            item { Text("Letzte Messungen", style = MaterialTheme.typography.titleMedium) }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                LineChart(listOf(hist.map { it.down.toFloat() }, hist.map { it.up.toFloat() }), listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary), Modifier.fillMaxWidth().height(110.dp), labelFormat = { "${it.toInt()}" }, fill = false)
                Note("Blau: Download, andere Farbe: Upload (Mbit/s)")
            } } }
            items(hist.reversed()) { e ->
                ListItem(
                    headlineContent = { Text("↓ ${f1(e.down)} · ↑ ${f1(e.up)} Mbit/s") },
                    supportingContent = { Text("${fmtTime(e.time)} · Latenz ${f1(e.ping)} ms") },
                )
            }
        }
        run.error?.let { e -> item { Text("Test abgebrochen: $e", color = MaterialTheme.colorScheme.error) } }
    }
}
