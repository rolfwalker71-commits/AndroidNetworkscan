package ch.rolfwalker.networkscan

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.viewModels
import ch.rolfwalker.networkscan.ui.tools.ToolId
import ch.rolfwalker.networkscan.ui.tools.ToolsScreen
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.input.VisualTransformation
import ch.rolfwalker.networkscan.inventory.Inventory
import ch.rolfwalker.networkscan.tools.Geo
import ch.rolfwalker.networkscan.ui.AppTheme
import ch.rolfwalker.networkscan.ui.Avatar
import ch.rolfwalker.networkscan.ui.EntryRow
import ch.rolfwalker.networkscan.ui.Glyph
import ch.rolfwalker.networkscan.ui.ScreenTitle
import ch.rolfwalker.networkscan.ui.SectionLabel
import ch.rolfwalker.networkscan.ui.Segment
import ch.rolfwalker.networkscan.ui.SegmentGroup
import ch.rolfwalker.networkscan.probe.*
import ch.rolfwalker.networkscan.ui.Cards
import ch.rolfwalker.networkscan.ui.DevicesScreen
import ch.rolfwalker.networkscan.ui.LocalNetBanner
import ch.rolfwalker.networkscan.ui.TopologyScreen
import ch.rolfwalker.networkscan.ui.fmtTime
import ch.rolfwalker.networkscan.update.UpdateSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        setContent {
            AppTheme { Surface(Modifier.fillMaxSize()) { AppRoot(model) } }
        }
    }
}

private enum class Tab(val title: String, val icon: ImageVector) {
    DEVICES("Geräte", Glyph.devices),
    TOPOLOGY("Topologie", Glyph.tree),
    TOOLS("Tools", Glyph.tools),
    SETTINGS("Einstellungen", Glyph.settings),
}

@Composable
private fun AppRoot(model: AppModel) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.DEVICES) }
    var tool by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(selected = tab == t, onClick = { tab = t }, icon = { Icon(t.icon, contentDescription = null) }, label = { Text(t.title) })
                }
            }
        },
    ) { pad ->
        val body = Modifier.padding(pad)
        when (tab) {
            Tab.DEVICES -> DevicesScreen(model, body) { shareCsv(ctx, model.inv) }
            Tab.TOPOLOGY -> TopologyScreen(model, body)
            Tab.TOOLS -> ToolsScreen(model, body, tool) { tool = it }
            Tab.SETTINGS -> SettingsScreen(model, body)
        }
    }
}

/** CSV (semicolon separated, de-CH friendly) handed to the share sheet as text. */
private fun shareCsv(ctx: Context, inv: Inventory) {
    fun q(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
    val csv = buildString {
        appendLine("Name;IP;MAC;Hersteller;Status;Kategorie;Verbindung;Modell;Offene Ports;Dienste;Zuerst im Inventar;Zuletzt anwesend;Notiz")
        inv.devices.sortedBy { it.ip?.let(::ipKey) ?: Long.MAX_VALUE }.forEach { d ->
            appendLine(listOf(
                d.displayName, d.ip.orEmpty(), d.mac.orEmpty(), d.vendor, if (d.present) "aktiv" else "offline", d.category,
                listOf(d.iface, d.speed?.let { "$it Mbit/s" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" "),
                d.model, d.ports.joinToString(" "), d.services.joinToString(" | "), fmtTime(d.firstSeen), fmtTime(d.lastSeen), d.note,
            ).joinToString(";") { q(it) })
        }
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Netzwerkscan ${stampFmt.format(Date(inv.lastScan))}")
        .putExtra(Intent.EXTRA_TEXT, csv)
    ctx.startActivity(Intent.createChooser(send, "Inventar teilen"))
}

private val stampFmt get() = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN)
private val ch get() = Locale.Builder().setLanguage("de").setRegion("CH").build()

private class StepState {
    val lines = mutableStateListOf<String>()
    var running by mutableStateOf(false)
    var done by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var ms by mutableLongStateOf(0)
}

private enum class Login(val title: String) { HOST("Router-Adresse"), USER("Benutzer"), PASS("Passwort") }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SettingsScreen(model: AppModel, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var host by model::host
    var user by model::user
    var pass by model::pass
    var keepPass by model::keepPass
    var maskMac by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var gatewayHint by remember { mutableStateOf("") }
    var diagnose by rememberSaveable { mutableStateOf(false) }
    var privacy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Login?>(null) }
    remember { Geo.load(ctx) }

    val steps = remember { Step.entries.associateWith { StepState() } }
    val found = remember { mutableStateMapOf<Step, Set<String>>() }

    var crash by remember { mutableStateOf(CrashLog.last()) }

    LaunchedEffect(Unit) {
        val s = NetInfo.snapshot(ctx)
        gatewayHint = s.gateway?.hostAddress.orEmpty()
        if (host.isBlank()) host = gatewayHint
    }

    suspend fun runStep(step: Step) {
        val st = steps.getValue(step)
        st.lines.clear(); st.running = true; st.done = false; st.failed = false
        val t0 = SystemClock.elapsedRealtime()
        val log: Log = { st.lines.add(it) }
        CrashLog.crumb("Schritt ${step.title} gestartet (lokales Netz ${if (LocalNet.granted(ctx)) "erlaubt" else "gesperrt"})")
        try {
            val snap = NetInfo.snapshot(ctx)
            if (step != Step.NET && !LocalNet.granted(ctx)) log(LocalNet.WARNING)
            when (step) {
                Step.NET -> NetInfo.describe(ctx, snap).forEach(log)
                Step.FRITZ -> {
                    model.saveCreds()
                    found[step] = FritzProbe.run(ctx, snap.network, host.trim(), user.trim(), pass, log)
                }
                Step.MDNS -> found[step] = MdnsProbe.run(ctx, log)
                Step.SSDP -> found[step] = SsdpProbe.run(ctx, snap.network, log)
                Step.SWEEP -> found[step] = SweepProbe.run(snap, log)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            st.lines.add("FEHLER ${e.javaClass.simpleName}: ${e.message}")
            st.failed = true
        } finally {
            st.ms = SystemClock.elapsedRealtime() - t0
            st.running = false
            st.done = true
        }
    }

    fun launchSteps(list: List<Step>) {
        if (busy) return
        scope.launch {
            busy = true
            try { list.forEach { runStep(it) } } finally { busy = false }
        }
    }

    BackHandler(diagnose) { diagnose = false }

    if (!diagnose) {
        LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { ScreenTitle("Einstellungen") }
            item { UpdateSection(alwaysShow = true) }
            if (crash != null) item {
                Segment(0, 1, onClick = { diagnose = true }, color = MaterialTheme.colorScheme.errorContainer) {
                    EntryRow("Letzter Absturz", "In der Diagnose ansehen", lead = { Avatar(Glyph.bug) }, trail = { Icon(Glyph.right, null) })
                }
            }
            item { LocalNetBanner() }
            item { SectionLabel("Fritz!Box-Zugang") }
            item {
                SegmentGroup {
                    Segment(0, 3, onClick = { editing = Login.HOST }) {
                        EntryRow(host.ifBlank { "Nicht eingetragen" }, "Router-Adresse" + if (gatewayHint.isNotEmpty()) " · Gateway: $gatewayHint" else "", lead = { Avatar(Glyph.router) })
                    }
                    Segment(1, 3, onClick = { editing = Login.USER }) {
                        EntryRow(user.ifBlank { "Nicht eingetragen" }, "Benutzer", lead = { Avatar(Glyph.person) })
                    }
                    Segment(2, 3, onClick = { editing = Login.PASS }) {
                        EntryRow(if (pass.isEmpty()) "Nicht eingetragen" else "••••••••", if (keepPass) "Passwort, verschlüsselt gemerkt" else "Passwort, wird nicht gemerkt", lead = { Avatar(Glyph.lock) })
                    }
                }
            }
            item {
                Text(
                    "Optional. In der Fritz!Box «Zugriff für Anwendungen» aktivieren und einen eigenen Benutzer mit minimalen Rechten anlegen.",
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { SectionLabel("Anzeige") }
            item {
                Segment(0, 1) {
                    EntryRow(
                        "Länderflaggen",
                        "Bei Ping, DNS und Co. Dafür fragt die App ipwho.is nach öffentlichen Adressen. Bei Anycast (1.1.1.1) zählt das Registrierungsland.",
                        subLines = 5, lead = { Avatar(Glyph.flag) }, trail = { Switch(Geo.enabled, { Geo.setEnabled(ctx, it) }) },
                    )
                }
            }
            item { SectionLabel("Mehr") }
            item {
                SegmentGroup {
                    Segment(0, 2, onClick = { diagnose = true }) {
                        EntryRow("Diagnose und Bericht", "Schritt für Schritt testen", lead = { Avatar(Glyph.bug) }, trail = { Icon(Glyph.right, null) })
                    }
                    Segment(1, 2, onClick = { privacy = true }) {
                        EntryRow("Datenschutz", "Deine Daten bleiben bei dir", lead = { Avatar(Glyph.shield) }, trail = { Icon(Glyph.right, null) })
                    }
                }
            }
            item { Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall) }
        }
    } else {
        Column(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { diagnose = false }) { Icon(Glyph.back, contentDescription = "Zurück") }
                Text("Diagnose und Bericht", style = MaterialTheme.typography.titleLarge)
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                crash?.let { trace ->
                    item {
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Letzter Absturz", style = MaterialTheme.typography.titleMedium)
                                SelectionContainer {
                                    Text(trace.take(2500), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 13.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Netzwerkscan-Absturz", trace))
                                    }) { Text("Kopieren") }
                                    OutlinedButton(onClick = { CrashLog.clear(); crash = null }) { Text("Verwerfen") }
                                }
                            }
                        }
                    }
                }
                item { LocalNetBanner() }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { launchSteps(Step.entries.toList()) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text(if (busy) "Läuft …" else "Alles testen")
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Step.entries.forEach { s ->
                                OutlinedButton(onClick = { launchSteps(listOf(s)) }, enabled = !busy) { Text(s.title.substringBefore(" (").substringBefore(" /")) }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(maskMac, { maskMac = it })
                            Text("MAC-Adressen im Bericht kürzen", style = MaterialTheme.typography.bodyMedium)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val text = buildReport(steps, found, maskMac)
                                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Netzwerkscan-Bericht", text))
                            }) { Text("Bericht kopieren") }
                            OutlinedButton(onClick = { FritzProbe.forgetPins(ctx) }) { Text("Zertifikat vergessen") }
                        }
                    }
                }
                val sum = summary(found)
                if (sum.isNotEmpty()) item {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Auswertung", style = MaterialTheme.typography.titleMedium)
                            SelectionContainer { Column { sum.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
                        }
                    }
                }
                items(Step.entries.toList()) { step -> StepCard(step, steps.getValue(step)) }
                item { Cards.HowScanWorks() }
                item { Cards.Topology() }
                item { Text("Schritt für Schritt testen, was im Netz antwortet. Der Bericht lässt sich kopieren.", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    if (privacy) {
        ModalBottomSheet(onDismissRequest = { privacy = false }) {
            Column(Modifier.padding(16.dp).navigationBarsPadding()) { Cards.Privacy() }
        }
    }

    editing?.let { field ->
        var value by remember(field) { mutableStateOf(when (field) { Login.HOST -> host.ifBlank { gatewayHint }; Login.USER -> user; Login.PASS -> pass }) }
        var keep by remember(field) { mutableStateOf(keepPass) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(field.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
                        visualTransformation = if (field == Login.PASS) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = if (field == Login.PASS) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
                    )
                    if (field == Login.PASS) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(keep, { keep = it })
                            Text("Passwort verschlüsselt merken", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text("Das Passwort bleibt auf diesem Gerät (Android Keystore) und erscheint nie im Bericht.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (field) {
                        Login.HOST -> host = value
                        Login.USER -> user = value
                        Login.PASS -> { pass = value; keepPass = keep }
                    }
                    model.saveCreds()
                    editing = null
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun StepCard(step: Step, st: StepState) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                when {
                    st.running -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    st.done -> Text(
                        if (st.failed) "Fehler" else "%.1f s".format(ch, st.ms / 1000.0),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (st.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (st.lines.isEmpty() && !st.running) Text("Noch nicht ausgeführt.", style = MaterialTheme.typography.bodySmall)
            SelectionContainer {
                Column {
                    st.lines.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp) }
                }
            }
        }
    }
}

private val MAC = Regex("(?<![0-9A-Fa-f:])(([0-9A-Fa-f]{2}:){3})([0-9A-Fa-f]{2}:){2}[0-9A-Fa-f]{2}(?![:0-9A-Fa-f])")

private fun buildReport(steps: Map<Step, StepState>, found: Map<Step, Set<String>>, maskMac: Boolean): String {
    val text = buildString {
        appendLine("Netzwerkscan ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${stampFmt.format(Date())}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        val sum = summary(found)
        if (sum.isNotEmpty()) { appendLine(); appendLine("== Auswertung =="); sum.forEach { appendLine(it) } }
        Step.entries.forEach { s ->
            val st = steps.getValue(s)
            appendLine()
            appendLine("== ${s.title}${if (st.done) " (%.1f s)".format(ch, st.ms / 1000.0) else " (nicht ausgeführt)"} ==")
            st.lines.forEach { appendLine(it) }
        }
    }
    return if (maskMac) MAC.replace(text) { it.groupValues[1] + "xx:xx:xx" } else text
}
