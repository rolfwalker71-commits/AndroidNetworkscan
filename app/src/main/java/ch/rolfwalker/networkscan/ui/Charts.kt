package ch.rolfwalker.networkscan.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/** Rounds up to 1, 2 or 5 times a power of ten, so axis labels stay readable. */
fun niceMax(v: Float): Float {
    if (v <= 0f) return 1f
    val p = 10f.pow(kotlin.math.floor(log10(v)))
    val n = v / p
    return p * when { n <= 1f -> 1f; n <= 2f -> 2f; n <= 5f -> 5f; else -> 10f }
}

/**
 * Live line chart; null samples leave a gap (lost ping). With [window] the newest sample sits at the right edge
 * and the line grows in from the right, so the chart "scrolls".
 */
@Composable
fun LineChart(
    series: List<List<Float?>>,
    colors: List<Color>,
    modifier: Modifier = Modifier.fillMaxWidth().height(160.dp),
    minY: Float = 0f,
    maxY: Float? = null,
    window: Int? = null,
    fill: Boolean = true,
    labelFormat: (Float) -> String = { it.toInt().toString() },
) {
    val measurer = rememberTextMeasurer()
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(modifier) {
        val top = maxY ?: niceMax((series.flatten().filterNotNull().maxOrNull() ?: 10f).coerceAtLeast(10f))
        val padL = 44.dp.toPx(); val padV = 8.dp.toPx()
        val w = size.width - padL; val h = size.height - 2 * padV
        fun y(v: Float) = padV + h - ((v - minY) / (top - minY)).coerceIn(0f, 1f) * h
        listOf(minY, (minY + top) / 2, top).forEach { v ->
            drawLine(grid, Offset(padL, y(v)), Offset(size.width, y(v)), strokeWidth = 1.dp.toPx())
            val t = measurer.measure(labelFormat(v), labelStyle)
            drawText(t, topLeft = Offset(0f, y(v) - t.size.height / 2f))
        }
        val count = window ?: (series.maxOfOrNull { it.size } ?: 0)
        if (count < 2) return@Canvas
        series.forEachIndexed { si, s ->
            val offset = count - s.size
            fun x(i: Int) = padL + (i + offset) * w / (count - 1)
            val path = Path(); var open = false
            val fillPath = Path()
            s.forEachIndexed { i, v ->
                if (v == null) { open = false; return@forEachIndexed }
                if (!open) { path.moveTo(x(i), y(v)); open = true } else path.lineTo(x(i), y(v))
            }
            drawPath(path, colors[si % colors.size], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            if (fill && si == 0 && s.all { it != null } && s.size > 1) {
                fillPath.moveTo(x(0), y(minY)); s.forEachIndexed { i, v -> fillPath.lineTo(x(i), y(v!!)) }
                fillPath.lineTo(x(s.size - 1), y(minY)); fillPath.close()
                drawPath(fillPath, Brush.verticalGradient(listOf(colors[0].copy(alpha = 0.35f), Color.Transparent)))
            }
            // lost samples: a small mark on the baseline
            s.forEachIndexed { i, v -> if (v == null) drawCircle(Color(0xFFE53935), 3.dp.toPx(), Offset(x(i), y(minY))) }
        }
    }
}

/** Animated gauge: 240° arc whose colour runs from [low] over [mid] to [high] with the value. */
@Composable
fun Gauge(
    value: Float, min: Float, max: Float, text: String, sub: String = "",
    modifier: Modifier = Modifier.size(200.dp),
    low: Color = MaterialTheme.colorScheme.error, mid: Color = Color(0xFFFFB300), high: Color = Color(0xFF43A047),
) {
    val f by animateFloatAsState(((value - min) / (max - min)).coerceIn(0f, 1f), tween(500), label = "gauge")
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.09f
            val inset = stroke / 2
            val s = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 150f, 240f, false, Offset(inset, inset), s, style = Stroke(stroke, cap = StrokeCap.Round))
            val c = if (f < 0.5f) lerp(low, mid, f * 2) else lerp(mid, high, (f - 0.5f) * 2)
            drawArc(c, 150f, 240f * f, false, Offset(inset, inset), s, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, style = MaterialTheme.typography.headlineMedium)
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Radar sweep; [blips] are (angle in degrees, radius 0..1). Blips flash when the sweep passes them. */
@Composable
fun Radar(running: Boolean, blips: List<Pair<Float, Float>>, modifier: Modifier = Modifier.size(220.dp)) {
    val ring = MaterialTheme.colorScheme.outlineVariant
    val sweep = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "radar")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "angle")
    val a = if (running) angle else 0f
    Canvas(modifier) {
        val c = center; val r = size.minDimension / 2 - 2.dp.toPx()
        listOf(0.33f, 0.66f, 1f).forEach { drawCircle(ring, r * it, c, style = Stroke(1.dp.toPx())) }
        drawLine(ring, Offset(c.x - r, c.y), Offset(c.x + r, c.y)); drawLine(ring, Offset(c.x, c.y - r), Offset(c.x, c.y + r))
        if (running) rotate(a, c) {
            for (i in 0 until 24) {
                drawArc(sweep.copy(alpha = 0.25f * (1 - i / 24f)), -i * 2f - 2f, 2.2f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
            }
            drawLine(sweep, c, Offset(c.x + r, c.y), strokeWidth = 2.dp.toPx())
        }
        blips.forEach { (deg, rad) ->
            val since = ((a - deg) % 360 + 360) % 360
            val alpha = if (running) 1f - since / 360f * 0.75f else 1f
            val rr = Math.toRadians(deg.toDouble())
            val p = Offset(c.x + (cos(rr) * rad * r).toFloat(), c.y + (sin(rr) * rad * r).toFloat())
            drawCircle(Color(0xFF43A047).copy(alpha = alpha), 5.dp.toPx(), p)
            if (abs(since) < 25f && running) drawCircle(Color(0xFF43A047).copy(alpha = 0.3f), 10.dp.toPx(), p)
        }
    }
}

@Composable
fun SparkLine(values: List<Float?>, color: Color, modifier: Modifier = Modifier.fillMaxWidth().height(36.dp)) {
    Canvas(modifier) {
        val max = niceMax(values.filterNotNull().maxOrNull() ?: 1f)
        if (values.size < 2) return@Canvas
        val path = Path(); var open = false
        values.forEachIndexed { i, v ->
            if (v == null) { open = false; return@forEachIndexed }
            val x = i * size.width / (values.size - 1); val y = size.height - (v / max).coerceIn(0f, 1f) * size.height
            if (!open) { path.moveTo(x, y); open = true } else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Suppress("unused")
private val keep: Dp = 0.dp
