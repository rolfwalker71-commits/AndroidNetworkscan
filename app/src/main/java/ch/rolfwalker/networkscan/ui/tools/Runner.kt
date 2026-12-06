package ch.rolfwalker.networkscan.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One cancellable run of a tool; it is stopped when the tool screen is left. */
class Runner(private val scope: CoroutineScope) {
    var running by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    private var job: Job? = null

    fun start(block: suspend CoroutineScope.() -> Unit) {
        stop()
        error = null
        running = true
        job = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Throwable) { error = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName }
            finally { running = false }
        }
    }

    fun stop() { job?.cancel(); job = null; running = false }
}

@Composable
fun rememberRunner(): Runner {
    val scope = rememberCoroutineScope()
    val r = remember { Runner(scope) }
    DisposableEffect(Unit) { onDispose { r.stop() } }
    return r
}

@Composable
fun StartStop(runner: Runner, start: String, stop: String = "Stopp", enabled: Boolean = true, onStart: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (runner.running) FilledTonalButton(onClick = { runner.stop() }) { Text(stop) }
        else Button(onClick = onStart, enabled = enabled) { Text(start) }
    }
}
