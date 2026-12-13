package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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

@Composable
fun DevicesScreen(model: AppModel, modifier: Modifier = Modifier, onShare: () -> Unit) {
    val inv = model.inv
    var filter by rememberSaveable { mutableStateOf(Filter.ACTIVE) }
    var query by rememberSaveable { mutableStateOf("") }
    var hideRandom by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val scanned = inv.lastScan > 0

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

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (scanned) 104.dp else 16.dp)) {
            item {
                PlaceHeader(model, if (scanned) "Geräte" else "Netzwerkscan") {
                    if (inv.devices.isNotEmpty()) {
                        IconButton(onClick = onShare) { Icon(Glyph.share, contentDescription = "CSV teilen") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Glyph.more, contentDescription = "Mehr") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Alte Geräte mit Zufalls-MAC ausblenden") },
                                    trailingIcon = { if (hideRandom) Icon(Glyph.check, "an") },
                                    onClick = { hideRandom = !hideRandom; menu = false },
                                )
                            }
                        }
                    }
                }
            }
            item { UpdateSection(Modifier.padding(bottom = 12.dp)) }
            item { LocalNetBanner(Modifier.padding(bottom = 12.dp)) }
            if (!scanned) {
                item { Cards.Welcome() }
                item { Spacer(Modifier.height(12.dp)) }
                item { Messages(model) }
                item { ScanButton(model) }
                item { Spacer(Modifier.height(12.dp)) }
                item { Cards.HowScanWorks() }
            } else {
                item { Summary(model) }
                item { Messages(model, Modifier.padding(top = 8.dp)) }
                item { SearchField(query) { query = it } }
                item {
                    Choices(
                        Filter.entries.map { "${it.label} ${counts[it]}" }, filter.ordinal, { filter = Filter.entries[it] },
                        Modifier.padding(bottom = 12.dp),
                    )
                }
                if (list.isEmpty()) item { Text("Keine Geräte in dieser Ansicht.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
                itemsIndexed(list, key = { _, d -> d.key }) { i, d ->
                    DeviceRow(d, own = d.ip != null && d.ip == inv.ownIp, index = i, count = list.size) { selected = d.key }
                }
            }
        }
        if (scanned) {
            ExtendedFloatingActionButton(
                onClick = { if (!model.scanning) model.scan() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = {
                    if (model.scanning) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    else Icon(Glyph.radar, null)
                },
                text = { Text(if (model.scanning) "Läuft …" else "Scannen") },
            )
        }
    }

    selected?.let { key ->
        inv.devices.firstOrNull { it.key == key }?.let { d -> DeviceSheet(model, d) { selected = null } } ?: run { selected = null }
    }
}

private fun searchText(d: Device) =
    listOf(d.displayName, d.vendor, d.fritzName, d.reverseName, d.mdnsName, d.ip.orEmpty(), d.mac.orEmpty(), d.model, d.category, d.note, d.services.joinToString(" "))
        .joinToString(" ").lowercase()

/** Big number of active devices, changes since the last scan and the router line. */
@Composable
private fun Summary(model: AppModel) {
    val inv = model.inv
    val on = MaterialTheme.colorScheme.onPrimaryContainer
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = on)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${inv.devices.count { it.present }}", style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Medium)
                Column {
                    Text("Geräte aktiv", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("von ${inv.devices.size} bekannten · Scan ${fmtTime(inv.lastScan)}", style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(inv.diff.added.size to "neu", inv.diff.gone.size to "weg", inv.diff.back.size to "wieder da").forEach { (n, label) ->
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text("$n", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val r = inv.router
            val wan = wanMbit(r.wanDown, r.wanType)?.let { d ->
                val u = wanMbit(r.wanUp, r.wanType)
                fun f(m: Long) = if (m >= 1000) "%.1f Gbit/s".format(swiss, m / 1000.0) else "$m Mbit/s"
                "${r.wanType.removePrefix("X_AVM-DE_")} ↓ ${f(d)} ↑ ${u?.let(::f) ?: "?"}"
            }
            val line = listOfNotNull(r.model.takeIf { it.isNotBlank() }?.let { "$it · FRITZ!OS ${r.firmware}" }, wan).joinToString("\n")
            Text(line.ifBlank { if (model.place.router) "mit Fritz!Box" else "ohne Router-Abfrage" }, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Scan progress, missing login and errors of the last run. */
@Composable
private fun Messages(model: AppModel, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (model.scanning && model.status.isNotBlank()) Text(model.status, style = MaterialTheme.typography.bodySmall)
        if (!model.hasLogin && model.place.router) {
            Text(
                "Ohne Fritz!Box-Zugang (Einstellungen) gibt es keine MAC-Adressen und keine Namen aus dem Router.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        model.errors.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun ScanButton(model: AppModel) {
    Button(onClick = { model.scan() }, enabled = !model.scanning, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp)) {
        if (model.scanning) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Glyph.radar, null)
        Spacer(Modifier.width(8.dp))
        Text(if (model.scanning) "Läuft …" else "Jetzt scannen", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    TextField(
        query, onQuery, Modifier.fillMaxWidth().padding(vertical = 12.dp), singleLine = true, shape = CircleShape,
        placeholder = { Text("Name, IP, MAC oder Dienst") },
        leadingIcon = { Icon(Glyph.search, null) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Glyph.close, "Suche löschen") } },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** Icon of a device whose maker is unknown, from its category. */
fun categoryIcon(category: String): ImageVector = when (category) {
    "Fritz!Box / Repeater" -> Glyph.router
    "Drucker" -> Glyph.printer
    "Media / TV" -> Glyph.tv
    "Smart Home" -> Glyph.bulb
    "Kamera" -> Glyph.camera
    "Computer / NAS" -> Glyph.nas
    "Server" -> Glyph.nas
    "Smartphone" -> Glyph.phone
    "WLAN-Gerät" -> Glyph.wifi
    else -> Glyph.devices
}

/** Round avatar with the maker's logo, else an icon for the kind of device. */
@Composable
fun DeviceAvatar(d: Device, size: androidx.compose.ui.unit.Dp = 44.dp) {
    if (d.vendor.isBlank()) Avatar(categoryIcon(d.category), size)
    else Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
        BrandBadge(d, size * 0.68f)
    }
}

@Composable
private fun DeviceRow(d: Device, own: Boolean, index: Int, count: Int, onClick: () -> Unit) {
    val tags = listOfNotNull(
        if (own) "Dieses Gerät" else null,
        if (d.isNew) "Neu" else null, if (d.isBack) "Wieder da" else null, if (d.isGone) "Weg" else null,
        if (d.scanSeen && !d.fritzActive && d.mac != null) "nur Scan" else null,
        if (d.mac == null) "ohne MAC" else null,
        if (d.guest) "Gast" else null,
    )
    Segment(
        index, count, Modifier.padding(bottom = 3.dp), onClick,
        color = if (d.present) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        EntryRow(
            d.displayName,
            listOfNotNull(d.ip, d.vendor.takeIf { it.isNotBlank() }, d.category, d.iface.takeIf { it.isNotBlank() }, if (!d.present) "zuletzt ${fmtTime(d.lastSeen)}" else null).joinToString(" · "),
            lead = { DeviceAvatar(d) },
            trail = if (tags.isEmpty()) null else ({
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    tags.forEach { Pill(it) }
                }
            }),
        )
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
    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DeviceAvatar(d, 64.dp)
                Column {
                    Text(d.displayName, style = MaterialTheme.typography.headlineSmall)
                    Text(d.category + if (d.present) " · online" else " · offline", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Eigener Name") }, singleLine = true, shape = MaterialTheme.shapes.small, colors = fieldColors)
            TextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Notiz") }, shape = MaterialTheme.shapes.small, colors = fieldColors)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { model.edit(d.key, name, note); scope.launch { sheet.hide(); onDismiss() } }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Speichern") }
                if (d.mac != null && !d.present) {
                    FilledTonalButton(onClick = { scope.launch { wolMsg = model.wake(d.mac) } }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Icon(Glyph.power, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Aufwecken")
                    }
                }
            }
            if (wolMsg.isNotEmpty()) Text(wolMsg, style = MaterialTheme.typography.bodySmall)
            val info = listOf(
                "Hersteller" to d.vendor.takeIf { it.isNotBlank() }?.let { "$it  (aus ${d.brandSource})" },
                "IP-Adresse" to d.ip,
                "MAC-Adresse" to d.mac?.let { it + if (d.randomMac) "  (zufällig/privat)" else "" },
                "Name im Router" to d.fritzName,
                "Reverse-DNS" to d.reverseName,
                "mDNS-Name" to d.mdnsName,
                "Modell (Router)" to d.model,
                "Geräteklasse" to d.deviceClass,
                "Verbindung" to listOfNotNull(d.iface.takeIf { it.isNotBlank() }, d.speed?.let { "$it Mbit/s" }).joinToString(" · "),
                "Gastnetz" to if (d.guest) "ja" else null,
                "Router" to if (d.fritzActive) "aktiv" else if (d.mac != null) "inaktiv" else "kennt das Gerät nicht",
                "Letzter Scan" to if (d.scanSeen) "antwortet" else "keine Antwort",
                "Offene Ports" to d.ports.joinToString(", "),
                "Zuerst im Inventar" to fmtTime(d.firstSeen),
                "Zuletzt anwesend" to fmtTime(d.lastSeen),
                "Dienste" to d.services.joinToString("\n"),
            ).mapNotNull { (k, v) -> v?.takeIf { it.isNotBlank() }?.let { k to it } }
            SelectionContainer {
                SegmentGroup {
                    info.forEachIndexed { i, (label, value) ->
                        Segment(i, info.size, color = MaterialTheme.colorScheme.surfaceContainerHigh) { Info(label, value) }
                    }
                }
            }
            if (!d.present) OutlinedButton(onClick = { model.forget(d.key); onDismiss() }) { Text("Aus dem Inventar entfernen") }
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(label, Modifier.width(130.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (label == "Dienste") Text(value, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
        else Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
