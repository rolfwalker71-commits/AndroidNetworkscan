package ch.rolfwalker.networkscan.ui.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.inventory.Device
import ch.rolfwalker.networkscan.inventory.Vendors
import ch.rolfwalker.networkscan.inventory.isRandomMac
import ch.rolfwalker.networkscan.inventory.wanMbit
import ch.rolfwalker.networkscan.probe.FritzProbe
import ch.rolfwalker.networkscan.probe.NetInfo
import ch.rolfwalker.networkscan.tools.Subnet
import ch.rolfwalker.networkscan.tools.TabList
import ch.rolfwalker.networkscan.ui.*
import ch.rolfwalker.networkscan.widget.WolWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun f1(v: Double) = String.format(swiss, "%.1f", v)

// ─── Fritz!Box live rate ────────────────────────────────────────────────────────────────────────

@Composable
fun FritzLiveTool(model: AppModel) {
    val ctx = LocalContext.current
    val snap = remember { NetInfo.snapshot(ctx) }
    var down by remember { mutableStateOf<List<Float>>(emptyList()) }
    var up by remember { mutableStateOf<List<Float>>(emptyList()) }
    val run = rememberRunner()
    val wan = model.inv.router
    val maxDown = wanMbit(wan.wanDown, wan.wanType)?.toFloat()
    ToolPage {
        item { LocalNetBanner() }
        if (!model.hasLogin) item { Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Text("Dieses Werkzeug liest die Datenrate direkt von der Fritz!Box. Trage zuerst unter «Einstellungen» die Zugangsdaten ein.", Modifier.padding(16.dp))
        } }
        item {
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val d = down.lastOrNull() ?: 0f
                Gauge(d, 0f, niceMax(maxOf(maxDown ?: 100f, d * 1.2f, 10f)), if (down.isEmpty()) "–" else f1(d.toDouble()), "Mbit/s abwärts", Modifier.size(220.dp))
                if (maxDown != null) Note("Anschluss: bis ${maxDown.toInt()} Mbit/s (${wan.wanType})")
            } }
        }
        item {
            StartStop(run, "Live-Messung starten", enabled = model.hasLogin) {
                down = emptyList(); up = emptyList()
                val host = model.host.trim().ifBlank { snap.gateway?.hostAddress.orEmpty() }
                run.start {
                    val s = FritzProbe.open(ctx, snap.network, host, model.user.trim(), model.pass)
                    // GetAddonInfos is missing on newer boxes (Fiber: "Invalid Action"); the byte counters exist everywhere, so the rate is their difference
                    var lastRx = -1L; var lastTx = -1L; var lastT = 0L
                    while (true) {
                        val r = withContext(Dispatchers.IO) { s.call("WANCommonInterfaceConfig:1", "GetTotalBytesReceived") to s.call("WANCommonInterfaceConfig:1", "GetTotalBytesSent") }
                        val now = System.nanoTime()
                        val rx = r.first["NewTotalBytesReceived"]?.toLongOrNull() ?: 0L
                        val tx = r.second["NewTotalBytesSent"]?.toLongOrNull() ?: 0L
                        if (lastRx >= 0 && now > lastT) {
                            val sec = (now - lastT) / 1e9
                            fun delta(a: Long, b: Long) = if (a >= b) a - b else a + (1L shl 32) - b   // 32-bit counter wrap
                            down = (down + (delta(rx, lastRx) * 8 / 1e6 / sec).toFloat()).takeLast(60)
                            up = (up + (delta(tx, lastTx) * 8 / 1e6 / sec).toFloat()).takeLast(60)
                        }
                        lastRx = rx; lastTx = tx; lastT = now
                        delay(1000)
                    }
                }
            }
        }
        item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            LineChart(listOf(down, up), listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary), window = 60, fill = true, labelFormat = { "${f1(it.toDouble())}" })
            Note("Blau: Download · andere Farbe: Upload (Mbit/s, Sekundentakt)")
        } } }
        item { StatRow("↓ jetzt" to (down.lastOrNull()?.let { f1(it.toDouble()) } ?: "–"), "↑ jetzt" to (up.lastOrNull()?.let { f1(it.toDouble()) } ?: "–"), "↓ Spitze" to (down.maxOrNull()?.let { f1(it.toDouble()) } ?: "–")) }
        run.error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error) } }
    }
}

// ─── Wake-on-LAN ────────────────────────────────────────────────────────────────────────────────

private val MAC_RX = Regex("^[0-9a-fA-F]{2}([:\\-]?[0-9a-fA-F]{2}){5}$")
fun normalizeMac(s: String): String? = if (MAC_RX.matches(s.trim())) s.trim().replace("-", "").replace(":", "").lowercase().chunked(2).joinToString(":") else null

@Composable
fun WolTool(model: AppModel) {
    val ctx = LocalContext.current
    val store = remember { TabList(ctx, "wol") }
    var favs by remember { mutableStateOf(store.load()) }
    var name by rememberSaveable { mutableStateOf("") }
    var mac by rememberSaveable { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val withMac = remember(model.inv) { model.inv.devices.filter { it.mac != null && !it.randomMac && favs.none { f -> f.second == it.mac } }.sortedBy { it.displayName.lowercase() } }
    ToolPage {
        item { LocalNetBanner() }
        item { Note("Weckt ein ausgeschaltetes Gerät im selben Netz (Wake-on-LAN muss im Gerät aktiviert sein). Es wird nur auf Tipp gesendet.") }
        if (favs.isEmpty()) item { Note("Noch keine Favoriten. Füge unten ein Gerät hinzu.") }
        items(favs) { (n, m) ->
            Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) { Text(n, style = MaterialTheme.typography.titleSmall); Text(m, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                FilledTonalButton(onClick = { scope.launch { msg = "$n: " + model.wake(m) } }) { Text("Aufwecken") }
                IconButton(onClick = { favs = favs.filter { it.second != m }; store.save(favs); WolWidget.refreshAll(ctx) }) { Icon(Icons.Default.Delete, contentDescription = "Entfernen") }
            } }
        }
        if (msg.isNotEmpty()) item { Note(msg) }
        item { HorizontalDivider() }
        item { Text("Gerät hinzufügen", style = MaterialTheme.typography.titleMedium) }
        if (withMac.isNotEmpty()) item {
            Box { OutlinedButton(onClick = { pick = true }) { Text("Aus dem Inventar wählen") }
                DropdownMenu(pick, { pick = false }) { withMac.take(80).forEach { d -> DropdownMenuItem(text = { Text("${d.displayName} · ${d.mac}") }, onClick = { name = d.displayName; mac = d.mac.orEmpty(); pick = false }) } } }
        }
        item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true) }
        item { OutlinedTextField(mac, { mac = it }, Modifier.fillMaxWidth(), label = { Text("MAC-Adresse (aa:bb:cc:dd:ee:ff)") }, singleLine = true, isError = mac.isNotBlank() && normalizeMac(mac) == null) }
        item { Button(onClick = {
            normalizeMac(mac)?.let { m -> favs = favs.filter { it.second != m } + (name.ifBlank { m } to m); store.save(favs); WolWidget.refreshAll(ctx); name = ""; mac = "" }
        }, enabled = normalizeMac(mac) != null) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Als Favorit speichern") } }
    }
}

// ─── Subnet calculator ──────────────────────────────────────────────────────────────────────────

@Composable
fun SubnetTool(model: AppModel) {
    val ctx = LocalContext.current
    val own = remember { NetInfo.snapshot(ctx).let { s -> s.ip?.hostAddress?.let { "$it/${s.prefix}" } } }
    var input by rememberSaveable { mutableStateOf(own ?: "192.168.1.10/24") }
    val r = remember(input) { Subnet.parse(input) }
    ToolPage {
        item { OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), label = { Text("Adresse/Präfix, z. B. 192.168.1.10/24") }, singleLine = true, isError = r == null) }
        if (own != null) item { AssistChip(onClick = { input = own }, label = { Text("Mein Netz: $own") }) }
        if (r == null) item { Note("Eingabe nicht lesbar. Erlaubt: 10.0.0.5/8, 192.168.1.1 255.255.255.0 oder nur eine Adresse (dann /24).") }
        r?.let {
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${it.network}/${it.prefix}", style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                Text("${String.format(swiss, "%,d", it.hosts)} Geräte möglich · ${it.kind}")
                Spacer(Modifier.height(12.dp))
                BitBar(it.prefix)
                Note("Blau: Netzanteil (${it.prefix} Bit) · grau: Geräteanteil (${32 - it.prefix} Bit)")
            } } }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Netzadresse" to it.network, "Broadcast" to it.broadcast, "Erstes Gerät" to it.first, "Letztes Gerät" to it.last, "Netzmaske" to it.mask, "Wildcard" to it.wildcard, "Maske binär" to it.maskBinary)
                    .forEach { (k, v) -> Column { Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v, fontFamily = FontFamily.Monospace, style = if (k == "Maske binär") MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge) } }
            } } }
        }
    }
}

@Composable
private fun BitBar(prefix: Int) {
    val net = MaterialTheme.colorScheme.primary
    val host = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        val gap = 2.dp.toPx(); val w = (size.width - gap * 31) / 32
        for (i in 0 until 32) {
            val extra = (i / 8) * 4.dp.toPx()
            drawRect(if (i < prefix) net else host, Offset(i * (w + gap) - extra * 0f, 0f), Size(w, size.height))
        }
    }
}

// ─── Vendor lookup ──────────────────────────────────────────────────────────────────────────────

@Composable
fun VendorTool(model: AppModel) {
    var input by rememberSaveable { mutableStateOf("") }
    val hex = input.filter { it.isLetterOrDigit() }.lowercase()
    val valid = hex.length >= 6 && hex.all { it in "0123456789abcdef" }
    val mac = if (valid) hex.padEnd(12, '0').take(12).chunked(2).joinToString(":") else null
    val raw = mac?.let { model.vendorOf(it) }
    val random = mac?.let { isRandomMac(it) } == true
    val hit = if (mac != null && raw != null) Vendors.detect(Device(key = mac, mac = mac), raw) else null
    ToolPage {
        item { OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), label = { Text("MAC-Adresse oder die ersten 6 Zeichen") }, singleLine = true, isError = input.isNotBlank() && !valid) }
        if (model.ouiSize == 0) item { Note("Die Herstellerliste (IEEE) ist in dieser Version nicht eingebaut. Es funktioniert nur die Erkennung über Namen und Dienste im Inventar.") }
        else item { Note("Herstellerliste: ${String.format(swiss, "%,d", model.ouiSize)} Einträge der IEEE, offline.") }
        if (valid && mac != null) item { Card(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                random -> { Text("Zufällige Adresse", style = MaterialTheme.typography.titleLarge); Text("Das zweite Bit des ersten Bytes ist gesetzt: Handys und PCs erzeugen solche Adressen für den Datenschutz (Private WLAN-Adresse). Es gibt dazu keinen Hersteller.", style = MaterialTheme.typography.bodyMedium) }
                raw != null -> {
                    BrandBadge(Device(key = mac, mac = mac, vendor = hit?.label.orEmpty(), brandKey = hit?.key.orEmpty()), 72.dp)
                    Text(raw, style = MaterialTheme.typography.titleLarge)
                    if (hit != null && hit.label != raw) Text("Marke: ${hit.label}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> Text("Unbekannt: Dieser Präfix steht nicht in der Liste.", style = MaterialTheme.typography.titleMedium)
            }
            Text(mac, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        } } }
    }
}
