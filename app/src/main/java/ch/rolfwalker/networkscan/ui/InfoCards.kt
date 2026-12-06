package ch.rolfwalker.networkscan.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import ch.rolfwalker.networkscan.inventory.BRAND_COLORS
import ch.rolfwalker.networkscan.inventory.BRAND_LOGOS
import ch.rolfwalker.networkscan.inventory.Device
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.R

/** Illustrated card: picture on top, headline and short explanation below. */
@Composable
fun InfoCard(@DrawableRes image: Int, title: String, text: String, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth()) {
        Image(painterResource(image), contentDescription = null, Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

object Cards {
    @Composable
    fun Welcome() = InfoCard(
        R.drawable.hero_devices,
        "Dein Heimnetz auf einen Blick",
        "Netzwerkscan führt ein Inventar aller Geräte in deinem Netz: Name, Adresse, Verbindungsart und was sie anbieten. " +
            "Nichts läuft im Hintergrund, es wird nur gescannt, wenn du es auslöst.",
    )

    @Composable
    fun HowScanWorks() = InfoCard(
        R.drawable.hero_scan,
        "So funktioniert der Scan",
        "Die Fritz!Box kennt alle Geräte samt MAC-Adresse. Ein Sweep und mDNS ergänzen offene Ports, Dienste und Geräte, die der Router nicht listet. " +
            "Beim nächsten Scan siehst du, was neu, weg oder wieder da ist.",
    )

    @Composable
    fun Topology() = InfoCard(
        R.drawable.hero_topology,
        "Topologie",
        "Der Baum zeigt, wie die Geräte an der Fritz!Box hängen: per Kabel oder WLAN, mit der aktuellen Datenrate. Tippe auf einen Knoten, um seinen Ast ein- oder auszuklappen. " +
            "Die Daten kommen aus dem letzten Scan mit Fritz!Box-Zugang.",
    )

    @Composable
    fun Privacy() = InfoCard(
        R.drawable.hero_privacy,
        "Deine Daten bleiben bei dir",
        "Das Fritz!Box-Passwort wird verschlüsselt im Android Keystore abgelegt. Das Inventar bleibt auf diesem Gerät, die App liest den Router nur und schreibt nichts. " +
            "Updates kommen über GitHub-Releases, sonst verbindet sie sich mit keinem Server im Internet.",
    )
}

/** Brand logo (tinted to the theme), or a letter badge when the brand has no logo; nothing if the maker is unknown. */
@Composable
fun BrandBadge(d: Device, size: Dp, modifier: Modifier = Modifier) {
    val logo = BRAND_LOGOS[d.brandKey]
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            logo != null -> Icon(painterResource(logo), contentDescription = d.vendor, Modifier.size(size * 0.8f), tint = brandTint(d.brandKey))
            d.vendor.isNotBlank() -> Box(Modifier.size(size * 0.8f).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Text(d.vendor.first().uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

/** Official brand colour; marks with too little contrast to the theme (very dark in the dark theme, very light in the light theme) fall back to the theme's text colour so they stay visible. */
@Composable
private fun brandTint(key: String): Color {
    val argb = BRAND_COLORS[key] ?: return MaterialTheme.colorScheme.onSurfaceVariant
    val c = Color(argb)
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val poor = if (dark) c.luminance() < 0.25f else c.luminance() > 0.55f
    return if (poor) MaterialTheme.colorScheme.onSurface else c
}
