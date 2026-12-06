package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.inventory.Device
import ch.rolfwalker.networkscan.inventory.wanMbit
import ch.rolfwalker.networkscan.probe.ipKey
import ch.rolfwalker.networkscan.update.UpdateSection
import kotlinx.coroutines.launch

private enum class Filter(val label: String) { ACTIVE("Aktiv"), CHANGES("Neu/Weg"), OFFLINE("Offline"), ALL("Alle") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevicesScreen(model: AppModel, modifier: Modifier = Modifier) {
    val inv = model.inv
    var filter by rememberSaveable { mutableStateOf(Filter.ACTIVE) }
    var query by rememberSaveable { mutableStateOf("") }
    var hideRandom by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    fun changed(d: Device) = d.isNew || d.isGone || d.isBack
    fun hiddenRandom(d: Device) = hideRandom && !d.present && d.randomMac && d.customName.isBlank()
    val counts = remember(inv, hideRandom) {
        mapOf(
            Filter.ACTIVE to inv.devices.count { it.present },
            Filter.CHANGES to inv.devices.count(::changed),
            Filter.OFFLINE to inv.devices.count { !it.present && !hiddenRandom(it) },
            Filter.ALL to inv.devices.count { !hiddenRandom(it) },
        )
    }
    val list = remember(inv, filter, query, hideRandom) {
        val q = query.trim().lowercase()
        inv.devices
            .filter {
                when (filter) {
                    Filter.ACTIVE -> it.present
                    Filter.CHANGES -> changed(it)
                    Filter.OFFLINE -> !it.present && !hiddenRandom(it)
                    Filter.ALL -> !hiddenRandom(it)
                }
            }
            .filter { q.isEmpty() || searchText(it).contains(q) }
            .sortedWith(
                if (filter == Filter.OFFLINE) compareByDescending<Device> { it.lastSeen }.thenBy { it.displayName.lowercase() }
                else compareBy<Device> { it.ip?.let(::ipKey) ?: Long.MAX_VALUE }.thenBy { it.displayName.lowercase() }
            )
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { UpdateSection() }
        item { LocalNetBanner() }
        item { ScanCard(model) }
        if (inv.lastScan == 0L) {
            item { Cards.Welcome() }
            item { Cards.HowScanWorks() }
        }
        if (inv.lastScan > 0) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Filter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} ${counts[f]}") })
                }
            }
        }
        if (inv.lastScan > 0) item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Suchen (Name, IP, MAC, Dienst)") }, singleLine = true)
        }
        if (filter == Filter.OFFLINE || filter == Filter.ALL) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(hideRandom, { hideRandom = it })
                Text("Alte Geräte mit Zufalls-MAC ausblenden", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (list.isEmpty() && inv.lastScan > 0) item { Text("Keine Geräte in dieser Ansicht.", style = MaterialTheme.typography.bodyMedium) }
        items(list, key = { it.key }) { d -> DeviceRow(d, own = d.ip != null && d.ip == inv.ownIp) { selected = d.key } }
    }

    selected?.let { key ->
        inv.devices.firstOrNull { it.key == key }?.let { d -> DeviceSheet(model, d) { selected = null } } ?: run { selected = null }
    }
}

private fun searchText(d: Device) =
    listOf(d.displayName, d.vendor, d.fritzName, d.reverseName, d.mdnsName, d.ip.orEmpty(), d.mac.orEmpty(), d.model, d.category, d.note, d.services.joinToString(" "))
        .joinToString(" ").lowercase()

@Composable
private fun ScanCard(model: AppModel) {
    val inv = model.inv
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val r = inv.router
            if (r.model.isNotBlank()) {
                Text("${r.model} · FRITZ!OS ${r.firmware}", style = MaterialTheme.typography.titleMedium)
            } else {
                Text("Netzwerk", style = MaterialTheme.typography.titleMedium)
            }
            wanMbit(r.wanDown, r.wanType)?.let { d ->
                val u = wanMbit(r.wanUp, r.wanType)
                fun f(m: Long) = if (m >= 1000) "%.1f Gbit/s".format(ch.rolfwalker.networkscan.ui.swiss, m / 1000.0) else "$m Mbit/s"
                Text("Internet: ${r.wanType.removePrefix("X_AVM-DE_")} · ↓ ${f(d)} ↑ ${u?.let(::f) ?: "?"}", style = MaterialTheme.typography.bodySmall)
            }
            if (inv.lastScan > 0) {
                Text("Letzter Scan: ${fmtTime(inv.lastScan)}", style = MaterialTheme.typography.bodyMedium)
                val d = inv.diff
                Text(
                    "${inv.devices.count { it.present }} aktiv von ${inv.devices.size} bekannten · neu ${d.added.size} · weg ${d.gone.size} · wieder da ${d.back.size}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!model.hasLogin) {
                Text(
                    "Ohne Fritz!Box-Zugang (Einstellungen) gibt es keine MAC-Adressen und keine Namen aus dem Router.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { model.scan() }, enabled = !model.scanning) { Text(if (model.scanning) "Läuft …" else "Jetzt scannen") }
                if (model.scanning) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(model.status, style = MaterialTheme.typography.bodySmall)
                }
            }
            model.errors.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun DeviceRow(d: Device, own: Boolean, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(
        containerColor = if (d.present) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(if (d.present) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
            Spacer(Modifier.width(10.dp))
            BrandBadge(d, 32.dp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(d.displayName, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(
                    listOfNotNull(d.ip, d.vendor.takeIf { it.isNotBlank() }, d.category, d.iface.takeIf { it.isNotBlank() }, if (!d.present) "zuletzt ${fmtTime(d.lastSeen)}" else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                )
            }
            val tags = listOfNotNull(
                if (own) "Dieses Gerät" else null,
                if (d.isNew) "Neu" else null, if (d.isBack) "Wieder da" else null, if (d.isGone) "Weg" else null,
                if (d.scanSeen && !d.fritzActive && d.mac != null) "nur Scan" else null,
                if (d.mac == null) "ohne MAC" else null,
                if (d.guest) "Gast" else null,
            )
            if (tags.isNotEmpty()) Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceSheet(model: AppModel, d: Device, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember(d.key) { mutableStateOf(d.customName) }
    var note by remember(d.key) { mutableStateOf(d.note) }
    var wolMsg by remember(d.key) { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BrandBadge(d, 48.dp)
                Text(d.displayName, style = MaterialTheme.typography.titleLarge)
            }
            Text(d.category + if (d.present) " · online" else " · offline", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Eigener Name") }, singleLine = true)
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Notiz") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.edit(d.key, name, note); scope.launch { sheet.hide(); onDismiss() } }) { Text("Speichern") }
                if (d.mac != null && !d.present) OutlinedButton(onClick = { scope.launch { wolMsg = model.wake(d.mac) } }) { Text("Aufwecken") }
            }
            if (wolMsg.isNotEmpty()) Text(wolMsg, style = MaterialTheme.typography.bodySmall)
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Info("Hersteller", d.vendor.takeIf { it.isNotBlank() }?.let { "$it  (aus ${d.brandSource})" })
                    Info("IP-Adresse", d.ip)
                    Info("MAC-Adresse", d.mac?.let { it + if (d.randomMac) "  (zufällig/privat)" else "" })
                    Info("Name im Router", d.fritzName)
                    Info("Reverse-DNS", d.reverseName)
                    Info("mDNS-Name", d.mdnsName)
                    Info("Modell (Router)", d.model)
                    Info("Geräteklasse", d.deviceClass)
                    Info("Verbindung", listOfNotNull(d.iface.takeIf { it.isNotBlank() }, d.speed?.let { "$it Mbit/s" }).joinToString(" · "))
                    Info("Gastnetz", if (d.guest) "ja" else null)
                    Info("Router", if (d.fritzActive) "aktiv" else if (d.mac != null) "inaktiv" else "kennt das Gerät nicht")
                    Info("Letzter Scan", if (d.scanSeen) "antwortet" else "keine Antwort")
                    Info("Offene Ports", d.ports.joinToString(", "))
                    Info("Zuerst im Inventar", fmtTime(d.firstSeen))
                    Info("Zuletzt anwesend", fmtTime(d.lastSeen))
                    if (d.services.isNotEmpty()) {
                        Text("Dienste", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        d.services.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp) }
                    }
                }
            }
            if (!d.present) OutlinedButton(onClick = { model.forget(d.key); onDismiss() }) { Text("Aus dem Inventar entfernen") }
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Info(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row {
        Text(label, Modifier.width(130.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
