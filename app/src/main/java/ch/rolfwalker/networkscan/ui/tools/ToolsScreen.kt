package ch.rolfwalker.networkscan.ui.tools

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.R
import ch.rolfwalker.networkscan.tools.Geo
import androidx.compose.ui.platform.LocalContext
import ch.rolfwalker.networkscan.ui.InfoCard
import ch.rolfwalker.networkscan.ui.LocalNetBanner

enum class ToolGroup(val title: String, @DrawableRes val image: Int) {
    REACH("Erreichbarkeit", R.drawable.tools_reach),
    INTERNET("DNS und Internet", R.drawable.tools_internet),
    RADIO("Funk und Prüfen", R.drawable.tools_radio),
    EXTRA("Fritz!Box und Hilfsmittel", R.drawable.tools_extra),
}

enum class ToolId(val title: String, val blurb: String, val icon: ImageVector, val group: ToolGroup) {
    PING("Ping", "Antwortzeit live als Kurve", Icons.Default.Refresh, ToolGroup.REACH),
    TRACE("Traceroute", "Der Weg zum Ziel, Station für Station", Icons.Default.Place, ToolGroup.REACH),
    PORTS("Port-Scanner", "Offene Dienste mit Radar", Icons.Default.Search, ToolGroup.REACH),
    LATENCY("Latenz-Monitor", "Mehrere Ziele mit Ampel", Icons.Default.Notifications, ToolGroup.REACH),
    DNS("DNS-Abfrage", "A, MX, TXT … mit Antwortzeit", Icons.Default.List, ToolGroup.INTERNET),
    WHOIS("WHOIS / RDAP", "Inhaber einer Domain oder IP", Icons.Default.Info, ToolGroup.INTERNET),
    PUBLICIP("Öffentliche IP", "Adresse, Anbieter, Land", Icons.Default.LocationOn, ToolGroup.INTERNET),
    SPEED("Speedtest", "Tempo, Latenz, Verlauf", Icons.Default.PlayArrow, ToolGroup.INTERNET),
    WIFI("WLAN-Analyse", "Netze und Kanalbelegung", Icons.Default.Share, ToolGroup.RADIO),
    SIGNAL("Signal-Messgerät", "WLAN-Stärke live", Icons.Default.Call, ToolGroup.RADIO),
    TLS("TLS-Zertifikat", "Aussteller und Ablauf", Icons.Default.Lock, ToolGroup.RADIO),
    HTTP("HTTP-Check", "Status, Weiterleitungen, Zeit", Icons.Default.Check, ToolGroup.RADIO),
    FRITZLIVE("Fritz!Box live", "Datenrate des Anschlusses", Icons.Default.Home, ToolGroup.EXTRA),
    WOL("Wake-on-LAN", "Geräte aufwecken", Icons.Default.Favorite, ToolGroup.EXTRA),
    SUBNET("Subnetz-Rechner", "Netz, Broadcast, Hosts", Icons.Default.Build, ToolGroup.EXTRA),
    VENDOR("Hersteller-Suche", "MAC-Adresse → Hersteller", Icons.Default.Star, ToolGroup.EXTRA),
}

/** Title of the current screen for the top bar. */
@Composable
fun ToolsScreen(model: AppModel, modifier: Modifier = Modifier, openName: String?, onOpen: (String?) -> Unit) {
    val ctx = LocalContext.current
    remember { Geo.load(ctx) }
    val tool = openName?.let { n -> ToolId.entries.firstOrNull { it.name == n } }
    BackHandler(tool != null) { onOpen(null) }
    Box(modifier.fillMaxSize()) {
        if (tool == null) Overview(onOpen = { onOpen(it.name) })
        else when (tool) {
            ToolId.PING -> PingTool(model)
            ToolId.TRACE -> TracerouteTool(model)
            ToolId.PORTS -> PortScanTool(model)
            ToolId.LATENCY -> LatencyTool(model)
            ToolId.DNS -> DnsTool(model)
            ToolId.WHOIS -> WhoisTool(model)
            ToolId.PUBLICIP -> PublicIpTool(model)
            ToolId.SPEED -> SpeedTool(model)
            ToolId.WIFI -> WifiTool(model)
            ToolId.SIGNAL -> SignalTool(model)
            ToolId.TLS -> TlsTool(model)
            ToolId.HTTP -> HttpTool(model)
            ToolId.FRITZLIVE -> FritzLiveTool(model)
            ToolId.WOL -> WolTool(model)
            ToolId.SUBNET -> SubnetTool(model)
            ToolId.VENDOR -> VendorTool(model)
        }
    }
}

@Composable
private fun Overview(onOpen: (ToolId) -> Unit) {
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { InfoCard(R.drawable.tools_hero, "Netzwerktools", "16 Werkzeuge für Messen, Prüfen und Aufwecken. Alles läuft nur, wenn du es startest; im Hintergrund passiert nichts.") }
        item { LocalNetBanner() }
        ToolGroup.entries.forEach { g ->
            item(key = g.name) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box {
                        Image(painterResource(g.image), null, Modifier.fillMaxWidth().aspectRatio(2f).clip(MaterialTheme.shapes.large), contentScale = ContentScale.Crop)
                        Text(g.title, Modifier.align(Alignment.BottomStart).padding(12.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.titleMedium)
                    }
                    ToolId.entries.filter { it.group == g }.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { t -> Tile(t, Modifier.weight(1f)) { onOpen(t) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Länderflaggen anzeigen", style = MaterialTheme.typography.titleSmall)
                        Text("Bei Ping, Traceroute, DNS und Co. erscheint die Flagge des Landes. Dafür fragt die App ipwho.is nach öffentlichen Adressen (private Adressen bleiben im Gerät). Bei Anycast-Diensten wie 1.1.1.1 ist es das Registrierungsland, nicht der nächste Server.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(Geo.enabled, { Geo.setEnabled(ctx, it) })
                }
            }
        }
    }
}

@Composable
private fun Tile(t: ToolId, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier.clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(t.icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
            }
            Column { Text(t.title, style = MaterialTheme.typography.titleSmall); Text(t.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
