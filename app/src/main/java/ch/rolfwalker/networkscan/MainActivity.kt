package ch.rolfwalker.networkscan

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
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
import ch.rolfwalker.networkscan.probe.*
import ch.rolfwalker.networkscan.update.UpdateSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(applicationContext)
        setContent {
            val dark = isSystemInDarkTheme()
            val ctx = LocalContext.current
            MaterialTheme(colorScheme = if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)) {
                Surface(Modifier.fillMaxSize()) { ProbeScreen() }
            }
        }
    }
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProbeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("fritz", Context.MODE_PRIVATE) }

    var host by remember { mutableStateOf(prefs.getString("host", "").orEmpty()) }
    var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
    var pass by remember { mutableStateOf(prefs.getString("pass", null)?.let { SecretStore.decrypt(it) }.orEmpty()) }
    var keepPass by remember { mutableStateOf(prefs.getBoolean("keep", true)) }
    var maskMac by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var gatewayHint by remember { mutableStateOf("") }

    val steps = remember { Step.entries.associateWith { StepState() } }
    val found = remember { mutableStateMapOf<Step, Set<String>>() }

    var crash by remember { mutableStateOf(CrashLog.last()) }
    var localNet by remember { mutableStateOf(LocalNet.granted(ctx)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localNet = LocalNet.granted(ctx) }
    LifecycleResumeEffect(Unit) { localNet = LocalNet.granted(ctx); onPauseOrDispose { } }

    LaunchedEffect(Unit) {
        val s = NetInfo.snapshot(ctx)
        gatewayHint = s.gateway?.hostAddress.orEmpty()
        if (host.isBlank()) host = gatewayHint
    }

    fun saveFritzPrefs() {
        prefs.edit().putString("host", host).putString("user", user).putBoolean("keep", keepPass)
            .apply { if (keepPass && pass.isNotEmpty()) putString("pass", SecretStore.encrypt(pass)) else remove("pass") }
            .apply()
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
                    saveFritzPrefs()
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

    Scaffold(topBar = { TopAppBar(title = { Text("Netzwerkscan · Test") }) }) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { UpdateSection() }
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
            if (!localNet) item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Zugriff aufs lokale Netz nötig", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Android 17 sperrt Verbindungen zu Geräten im Heimnetz, solange die Berechtigung «Geräte in der Nähe» / lokales Netz fehlt. " +
                                "Ohne sie findet kein Scan etwas und die Fritz!Box antwortet nicht.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { permLauncher.launch(LocalNet.PERMISSION) }) { Text("Erlauben") }
                            OutlinedButton(onClick = {
                                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                            }) { Text("App-Einstellungen") }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Fritz!Box-Zugang", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Optional. In der Fritz!Box «Zugriff für Anwendungen» aktivieren und einen eigenen Benutzer mit minimalen Rechten anlegen. " +
                                "Das Passwort bleibt auf diesem Gerät (Android Keystore) und erscheint nie im Bericht.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedTextField(host, { host = it }, Modifier.fillMaxWidth(), label = { Text("Router-Adresse") }, singleLine = true,
                            supportingText = { if (gatewayHint.isNotEmpty()) Text("Gateway dieses Netzes: $gatewayHint") })
                        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Benutzer") }, singleLine = true)
                        OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Passwort") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(keepPass, { keepPass = it })
                            Text("Passwort verschlüsselt merken", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { launchSteps(Step.entries.toList()) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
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
            item { Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.labelSmall) }
        }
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
