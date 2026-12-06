package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.probe.ipKey

@Composable
fun ToolPage(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** Text field for a host or IP with a drop-down of the devices of the inventory (active ones, by address). */
@Composable
fun TargetField(model: AppModel, value: String, onValue: (String) -> Unit, label: String = "Ziel (IP oder Name)", enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val devices = remember(model.inv) { model.inv.devices.filter { it.present && it.ip != null }.sortedBy { ipKey(it.ip!!) } }
    Box {
        OutlinedTextField(
            value, onValue, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, enabled = enabled,
            trailingIcon = {
                if (devices.isNotEmpty()) IconButton(onClick = { open = true }, enabled = enabled) { Icon(Icons.Default.ArrowDropDown, contentDescription = "Gerät wählen") }
            },
        )
        DropdownMenu(open, { open = false }) {
            devices.take(60).forEach { d ->
                DropdownMenuItem(text = { Text("${d.displayName} · ${d.ip}") }, onClick = { onValue(d.ip!!); open = false })
            }
        }
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun StatRow(vararg stats: Pair<String, String>) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            stats.forEach { (l, v) -> Stat(l, v) }
        }
    }
}

@Composable
fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
