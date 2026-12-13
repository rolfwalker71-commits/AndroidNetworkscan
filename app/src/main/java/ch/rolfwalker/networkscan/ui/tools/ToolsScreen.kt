package ch.rolfwalker.networkscan.ui.tools

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.ui.Glyph
import ch.rolfwalker.networkscan.ui.ScreenTitle
import ch.rolfwalker.networkscan.tools.Geo
import androidx.compose.ui.platform.LocalContext
import ch.rolfwalker.networkscan.ui.LocalNetBanner

enum class ToolGroup(val title: String) {
    REACH("Erreichbarkeit"),
    INTERNET("DNS und Internet"),
    RADIO("Funk und Prüfen"),
    EXTRA("Fritz!Box und Hilfsmittel"),
}

enum class ToolId(val title: String, val short: String, val icon: ImageVector, val group: ToolGroup) {
    PING("Ping", "Ping", Glyph.pulse, ToolGroup.REACH),
    TRACE("Traceroute", "Route", Glyph.route, ToolGroup.REACH),
    PORTS("Port-Scanner", "Ports", Glyph.radar, ToolGroup.REACH),
    LATENCY("Latenz-Monitor", "Latenz", Glyph.bars, ToolGroup.REACH),
    DNS("DNS-Abfrage", "DNS", Glyph.dns, ToolGroup.INTERNET),
    WHOIS("WHOIS / RDAP", "WHOIS", Glyph.info, ToolGroup.INTERNET),
    PUBLICIP("Öffentliche IP", "Öffentl. IP", Glyph.globe, ToolGroup.INTERNET),
    SPEED("Speedtest", "Speedtest", Glyph.gauge, ToolGroup.INTERNET),
    WIFI("WLAN-Analyse", "WLAN", Glyph.wifi, ToolGroup.RADIO),
    SIGNAL("Signal-Messgerät", "Signal", Glyph.signal, ToolGroup.RADIO),
    TLS("TLS-Zertifikat", "TLS", Glyph.lock, ToolGroup.RADIO),
    HTTP("HTTP-Check", "HTTP", Glyph.checkCircle, ToolGroup.RADIO),
    FRITZLIVE("Fritz!Box live", "Fritz live", Glyph.router, ToolGroup.EXTRA),
    WOL("Wake-on-LAN", "Aufwecken", Glyph.power, ToolGroup.EXTRA),
    SUBNET("Subnetz-Rechner", "Subnetz", Glyph.calc, ToolGroup.EXTRA),
    VENDOR("Hersteller-Suche", "Hersteller", Glyph.tag, ToolGroup.EXTRA),
}

/** Title of the current screen for the top bar. */
@Composable
fun ToolsScreen(model: AppModel, modifier: Modifier = Modifier, openName: String?, onOpen: (String?) -> Unit) {
    val ctx = LocalContext.current
    remember { Geo.load(ctx) }
    val tool = openName?.let { n -> ToolId.entries.firstOrNull { it.name == n } }
    BackHandler(tool != null) { onOpen(null) }
    Column(modifier.fillMaxSize()) {
        if (tool == null) Overview(onOpen = { onOpen(it.name) })
        else {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { onOpen(null) }) { Icon(Glyph.back, contentDescription = "Zurück") }
                Text(tool.title, style = MaterialTheme.typography.titleLarge)
            }
            when (tool) {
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
}

@Composable
private fun Overview(onOpen: (ToolId) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // one tone per group, all from the wallpaper palette
    val tones = listOf(
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
        scheme.surfaceContainerHighest to scheme.onSurface,
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ScreenTitle("Tools") }
        item { LocalNetBanner() }
        items(ToolGroup.entries) { g ->
            val (container, content) = tones[g.ordinal]
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainer)) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(g.title, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleSmall, color = scheme.primary, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth()) {
                        ToolId.entries.filter { it.group == g }.forEach { t -> Tile(t, container, content, Modifier.weight(1f)) { onOpen(t) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(t: ToolId, container: Color, content: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = t.title, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(width = 64.dp, height = 52.dp).clip(MaterialTheme.shapes.small).background(container), contentAlignment = Alignment.Center) {
            Icon(t.icon, null, Modifier.size(26.dp), tint = content)
        }
        Text(t.short, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
