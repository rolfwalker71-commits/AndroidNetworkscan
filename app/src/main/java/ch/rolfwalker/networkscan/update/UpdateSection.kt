package ch.rolfwalker.networkscan.update

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ch.rolfwalker.networkscan.ui.Avatar
import ch.rolfwalker.networkscan.ui.EntryRow
import ch.rolfwalker.networkscan.ui.Glyph
import ch.rolfwalker.networkscan.ui.Segment
import kotlinx.coroutines.launch

/**
 * In-app update card (sideloaded APK from the GitHub releases). Checks at most every 6 hours and renders nothing
 * unless a newer APK exists (or one is being downloaded/installed).
 */
@Composable
fun UpdateSection(modifier: Modifier = Modifier, alwaysShow: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    LaunchedEffect(Unit) { Updater.check(ctx) }
    val canInstall = remember(tick) { Updater.canInstall(ctx) }
    val st = Updater.state
    val active = st is Updater.State.Available || st is Updater.State.Downloading || st is Updater.State.Installing || st is Updater.State.Failed
    if (!active && !alwaysShow) return
    if (!active && st !is Updater.State.Checking) {
        Segment(0, 1, modifier) {
            EntryRow(
                "App ist aktuell", "Version ${Updater.currentVersion}",
                lead = { Avatar(Glyph.update, container = MaterialTheme.colorScheme.primaryContainer, tint = MaterialTheme.colorScheme.onPrimaryContainer) },
                trail = { FilledTonalButton(onClick = { scope.launch { Updater.check(ctx, force = true) } }) { Text("Prüfen") } },
            )
        }
        return
    }

    fun start(r: Updater.Release) {
        if (!Updater.canInstall(ctx)) Updater.openInstallPermission(ctx) else scope.launch { Updater.downloadAndInstall(ctx, r) }
    }

    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text("App-Update", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("Version ${Updater.currentVersion}", style = MaterialTheme.typography.bodySmall)
            }
            when (st) {
                is Updater.State.Available -> {
                    val r = st.release
                    Text("Neue Version verfügbar: ${r.name}", fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull("Build ${r.versionCode}", r.size.takeIf { it > 0 }?.let { "%.1f MB".format(java.util.Locale.GERMAN, it / 1_048_576.0) })
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (r.notes.isNotBlank()) Text(r.notes.trim().take(600), style = MaterialTheme.typography.bodyMedium)
                    if (!canInstall) Text(
                        "Android fragt einmalig, ob diese App Updates installieren darf. Erlauben und danach zurückkehren.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    )
                    Button(onClick = { start(r) }) { Text(if (canInstall) "Herunterladen und installieren" else "Installation erlauben") }
                }
                is Updater.State.Downloading -> {
                    Text("Lade ${st.release.name} herunter …")
                    LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth())
                }
                is Updater.State.Installing -> Row {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Installiere … Bitte die Android-Abfrage bestätigen.")
                }
                is Updater.State.Failed -> {
                    Text(st.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { start(st.release) }) { Text("Erneut versuchen") }
                }
                is Updater.State.Checking -> Row {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Suche nach Updates …")
                }
                else -> {}
            }
        }
    }
}
