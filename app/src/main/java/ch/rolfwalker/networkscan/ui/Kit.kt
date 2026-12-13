package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Large screen headline. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Medium)
}

/** Label above a group of entries. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 16.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
}

/** Corner shape of entry [index] of [count] in a segmented list: large outside, small between neighbours. */
fun segmentShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 24.dp else 6.dp
    val bottom = if (index == count - 1) 24.dp else 6.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** One entry of a segmented list. Neighbours are placed 3 dp apart. */
@Composable
fun Segment(
    index: Int, count: Int, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable () -> Unit,
) {
    Box(
        modifier.fillMaxWidth().clip(segmentShape(index, count)).background(color)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) { content() }
}

/** Segmented list from a set of entries. */
@Composable
fun SegmentGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
}

/** Round tonal container with a line icon. */
@Composable
fun Avatar(
    icon: ImageVector, size: Dp = 44.dp, modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.secondaryContainer, tint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Box(modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.52f), tint = tint)
    }
}

/** Leading part, title with an optional second line, trailing part. */
@Composable
fun EntryRow(
    title: String, sub: String? = null, modifier: Modifier = Modifier, subLines: Int = 2,
    lead: (@Composable () -> Unit)? = null, trail: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        lead?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = subLines, overflow = TextOverflow.Ellipsis)
            }
        }
        trail?.invoke()
    }
}

/** Small rounded status label. */
@Composable
fun Pill(
    text: String, modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primaryContainer, content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Text(
        text, modifier.clip(CircleShape).background(container).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = content, maxLines = 1,
    )
}

/** Connected button group: the selected choice is a pill, the others are only slightly rounded. */
@Composable
fun Choices(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Button(
                onClick = { onSelect(i) }, enabled = enabled,
                modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                shape = if (on) CircleShape else RoundedCornerShape(10.dp),
                colors = if (on) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
        }
    }
}
