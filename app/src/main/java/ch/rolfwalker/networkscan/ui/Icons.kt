package ch.rolfwalker.networkscan.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Flat line icons (24 x 24 grid, round caps) in the style of the illustrations; tinted by [androidx.compose.material3.Icon]. */
object Glyph {
    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"
    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

    private fun line(name: String, vararg paths: String, width: Float = 1.8f): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach {
            b.addPath(
                addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    val devices by lazy { line("devices", rect(2.5f, 5f, 13f, 10f, 2f), "M1.5 19h13", rect(17f, 9f, 5f, 10f, 1.5f)) }
    val tree by lazy { line("tree", circle(12f, 5f, 2.6f), circle(5f, 19f, 2.6f), circle(19f, 19f, 2.6f), "M12 8v4M5 16v-2a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v2") }
    val tools by lazy { line("tools", "M14.5 6.5a4 4 0 0 0-5.2 5.2L3.5 17.5l3 3 5.8-5.8a4 4 0 0 0 5.2-5.2l-2.6 2.6-2.6-.4-.4-2.6z") }
    val settings by lazy { line("settings", circle(12f, 12f, 3f), "M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1") }
    val search by lazy { line("search", circle(11f, 11f, 6.5f), "M16 16l4.5 4.5") }
    val share by lazy { line("share", circle(18f, 5f, 2.5f), circle(6f, 12f, 2.5f), circle(18f, 19f, 2.5f), "M8.2 10.8l7.6-4.4M8.2 13.2l7.6 4.4") }
    val radar by lazy { line("radar", circle(12f, 12f, 9f), circle(12f, 12f, 4.5f), "M12 12l6.3-6.3") }
    val pin by lazy { line("pin", "M12 21s7-6 7-11.5a7 7 0 1 0-14 0C5 15 12 21 12 21z", circle(12f, 9.5f, 2.5f)) }
    val down by lazy { line("down", "M7 10l5 5 5-5") }
    val right by lazy { line("right", "M9 6l6 6-6 6") }
    val back by lazy { line("back", "M19 12H5M11 6l-6 6 6 6") }
    val more by lazy { line("more", "M12 5.5v.01M12 12v.01M12 18.5v.01", width = 3f) }
    val close by lazy { line("close", "M6 6l12 12M18 6L6 18") }
    val check by lazy { line("check", "M5 12.5l4.5 4.5L19 7.5") }
    val checkCircle by lazy { line("checkCircle", circle(12f, 12f, 9f), "M8 12.5l3 3 5-6") }
    val laptop by lazy { line("laptop", rect(4.5f, 5f, 15f, 11f, 1.8f), "M2 19.5h20") }
    val phone by lazy { line("phone", rect(7f, 3f, 10f, 18f, 2.5f), "M11 17.5h2") }
    val tv by lazy { line("tv", rect(3f, 4.5f, 18f, 12f, 2f), "M8 20h8") }
    val router by lazy { line("router", rect(3f, 13f, 18f, 7f, 2f), "M7 16.5h.01M11 16.5h.01M15 13V8M12 6a4.5 4.5 0 0 1 6 0") }
    val nas by lazy { line("nas", rect(5f, 3f, 14f, 18f, 2f), "M9 8h6M9 12h6M12 17h.01") }
    val printer by lazy { line("printer", "M7 9V3.5h10V9", rect(3f, 9f, 18f, 8f, 2f), "M7 14h10v6.5H7z") }
    val camera by lazy { line("camera", rect(3f, 7f, 18f, 12f, 2.5f), circle(12f, 13f, 3.5f), "M8 7l1.5-3h5L16 7") }
    val bulb by lazy { line("bulb", "M9 17h6M10 20.5h4M8.5 14a6 6 0 1 1 7 0c-.7.6-1 1.6-1 3h-5c0-1.4-.3-2.4-1-3z") }
    val pulse by lazy { line("pulse", "M2.5 12h4.5l2.5-7 5 14 2.5-7h4.5") }
    val route by lazy { line("route", circle(6f, 19f, 2.5f), circle(18f, 5f, 2.5f), "M8.5 19H15a3.5 3.5 0 0 0 0-7H9a3.5 3.5 0 0 1 0-7h6.5") }
    val gauge by lazy { line("gauge", "M4 18a9 9 0 1 1 16 0", "M12 14l4-5") }
    val globe by lazy { line("globe", circle(12f, 12f, 9f), "M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18") }
    val info by lazy { line("info", circle(12f, 12f, 9f), "M12 11v5.5M12 7.5h.01") }
    val dns by lazy { line("dns", rect(4f, 4f, 16f, 7f, 2f), rect(4f, 13f, 16f, 7f, 2f), "M8 7.5h.01M8 16.5h.01") }
    val wifi by lazy { line("wifi", "M2.5 9a14 14 0 0 1 19 0M6 12.8a9 9 0 0 1 12 0M9.5 16.5a4 4 0 0 1 5 0M12 20h.01") }
    val signal by lazy { line("signal", "M4 20v-4M9.3 20v-8M14.6 20V8M20 20V4") }
    val bars by lazy { line("bars", "M4 4v16h16", "M8 16l3.5-5 3 3L19 7") }
    val lock by lazy { line("lock", rect(5f, 10.5f, 14f, 10f, 2.5f), "M8 10.5V8a4 4 0 0 1 8 0v2.5") }
    val power by lazy { line("power", "M12 3v9M7 6.5a8 8 0 1 0 10 0") }
    val calc by lazy { line("calc", rect(5f, 3f, 14f, 18f, 2f), "M8.5 7.5h7M8.5 12h.01M12 12h.01M15.5 12h.01M8.5 16.5h.01M12 16.5h.01M15.5 16.5h.01") }
    val tag by lazy { line("tag", "M3 12V4h8l10 10-8 8z", "M7.5 8h.01") }
    val stop by lazy { line("stop", rect(7f, 7f, 10f, 10f, 1.5f)) }
    val play by lazy { line("play", "M8 5.5l11 6.5-11 6.5z") }
    val shield by lazy { line("shield", "M12 3l8 3v6c0 5-3.5 8-8 9.5C7.5 20 4 17 4 12V6z") }
    val update by lazy { line("update", "M20 12a8 8 0 1 1-2.5-5.8M20 3.5V8h-4.5") }
    val flag by lazy { line("flag", "M5 21V4h12l-2 4 2 4H5") }
    val bug by lazy { line("bug", rect(8f, 8f, 8f, 12f, 4f), "M4 11h4M16 11h4M4 18l4-2M20 18l-4-2M9 5l2 3M15 5l-2 3") }
    val person by lazy { line("person", circle(12f, 8f, 3.5f), "M5 20a7 7 0 0 1 14 0") }
    val trash by lazy { line("trash", "M4 7h16M9 7V4.5h6V7M6.5 7l1 13h9l1-13") }
    val add by lazy { line("add", "M12 5v14M5 12h14") }
}
