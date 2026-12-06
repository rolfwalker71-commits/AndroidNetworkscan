package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.inventory.Place

/** Place switcher (home, office, hotel …) with a hint when the phone is in a network the app does not know yet. */
@Composable
fun PlaceBar(model: AppModel, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<Place?>(null) }   // edit existing
    var creating by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { model.refreshNetwork(); onPauseOrDispose { } }

    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                AssistChip(
                    onClick = { menu = true },
                    label = { Text(model.place.name) },
                    leadingIcon = { Icon(Icons.Default.LocationOn, null, Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) },
                    enabled = !model.scanning,
                )
                DropdownMenu(menu, { menu = false }) {
                    model.book.places.forEach { p ->
                        DropdownMenuItem(
                            text = { Text(p.name + if (p.id == model.place.id) "  ✓" else "") },
                            onClick = { menu = false; model.switchPlace(p.id) },
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Neuer Standort …") }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { menu = false; creating = true })
                    DropdownMenuItem(text = { Text("Standort bearbeiten …") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; dialog = model.place })
                }
            }
            Text(
                if (model.place.router) "mit Fritz!Box" else "ohne Router-Abfrage",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (val h = model.netHint) {
            is AppModel.NetHint.Unknown -> HintCard(
                "Neues Netzwerk (${h.net.substringBefore('|')})",
                "Du scheinst an einem anderen Ort zu sein, zum Beispiel bei der Arbeit oder im Hotel. Lege dafür einen eigenen Standort an, damit sich die Geräte nicht mischen.",
                "Standort anlegen",
            ) { creating = true }
            is AppModel.NetHint.Other -> HintCard(
                "Das ist das Netz «${h.place.name}»",
                "Wechsle den Standort, damit der Scan zum richtigen Inventar gehört.",
                "Zu «${h.place.name}» wechseln",
            ) { model.switchPlace(h.place.id) }
            null -> {}
        }
    }

    if (creating) PlaceDialog(null, onDismiss = { creating = false }, onSave = { n, r -> model.addPlace(n, r); creating = false }, onDelete = null)
    dialog?.let { p ->
        PlaceDialog(p, onDismiss = { dialog = null }, onSave = { n, r -> model.editPlace(p.id, n, r); dialog = null },
            onDelete = if (model.book.places.size > 1) ({ model.deletePlace(p.id); dialog = null }) else null)
    }
}

@Composable
private fun HintCard(title: String, text: String, action: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall)
            FilledTonalButton(onClick = onClick) { Text(action) }
        }
    }
}

@Composable
private fun PlaceDialog(place: Place?, onDismiss: () -> Unit, onSave: (String, Boolean) -> Unit, onDelete: (() -> Unit)?) {
    var name by rememberSaveable { mutableStateOf(place?.name ?: "") }
    var router by rememberSaveable { mutableStateOf(place?.router ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (place == null) "Neuer Standort" else "Standort bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name (z. B. Büro, Hotel Bern)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(router, { router = it })
                    Text("Fritz!Box abfragen", Modifier.weight(1f))
                }
                Text(
                    "Ohne Fritz!Box (Büro, Hotel, fremdes WLAN) sucht die App nur selbst: Ports, mDNS-Dienste und Namen. MAC-Adressen und Hersteller fehlen dann meist. " +
                        "In Firmen- und Hotelnetzen sehen sich Geräte oft nicht gegenseitig; dann findet der Scan wenig.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onDelete != null) {
                    if (!confirmDelete) TextButton(onClick = { confirmDelete = true }) { Text("Standort löschen …", color = MaterialTheme.colorScheme.error) }
                    else TextButton(onClick = onDelete) { Text("Wirklich löschen (mit allen Geräten dieses Standorts)", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, router) }, enabled = name.isNotBlank()) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
