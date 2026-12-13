package ch.rolfwalker.networkscan.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.graphics.Color
import android.widget.RemoteViews
import android.widget.Toast
import ch.rolfwalker.networkscan.MainActivity
import ch.rolfwalker.networkscan.R
import ch.rolfwalker.networkscan.inventory.Wol
import ch.rolfwalker.networkscan.probe.NetInfo
import ch.rolfwalker.networkscan.tools.TabList
import ch.rolfwalker.networkscan.tools.probeMs
import ch.rolfwalker.networkscan.ui.Status
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun ids(ctx: Context, cls: Class<*>): IntArray = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, cls))

private fun selfIntent(ctx: Context, cls: Class<*>, action: String, code: Int, mac: String? = null): PendingIntent =
    PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, cls).setAction(action).apply { mac?.let { putExtra("mac", it) } },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

/**
 * Latency widget: shows the last measurement of the router and the internet. It measures only when tapped
 * (no periodic updates), in line with the rest of the app.
 */
class LatencyWidget : AppWidgetProvider() {
    companion object {
        const val ACTION = "ch.rolfwalker.networkscan.widget.MEASURE"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widget_latency", Context.MODE_PRIVATE)

        private fun color(ms: Double?) = (when { ms == null -> Status.bad; ms < 40 -> Status.good; ms < 120 -> Status.warn; else -> Status.bad }).toArgb()
        private fun text(ms: Double?, has: Boolean) = if (!has) "–" else ms?.let { String.format(Locale.GERMAN, "%.0f ms", it) } ?: "keine Antwort"

        fun render(ctx: Context, mgr: AppWidgetManager, id: Int, busy: Boolean) {
            val p = prefs(ctx)
            val has = p.contains("t")
            val r = if (p.contains("router")) p.getFloat("router", 0f).toDouble().takeIf { it >= 0 } else null
            val n = if (p.contains("net")) p.getFloat("net", 0f).toDouble().takeIf { it >= 0 } else null
            val v = RemoteViews(ctx.packageName, R.layout.widget_latency)
            v.setTextViewText(R.id.w_router, if (busy) "…" else text(r, has)); v.setTextColor(R.id.w_router, if (busy || !has) Color.GRAY else color(r))
            v.setTextViewText(R.id.w_net, if (busy) "…" else text(n, has)); v.setTextColor(R.id.w_net, if (busy || !has) Color.GRAY else color(n))
            v.setTextViewText(R.id.w_time, if (busy) "Messe …" else if (has) SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN).format(Date(p.getLong("t", 0))) else "Tippen zum Messen")
            v.setOnClickPendingIntent(R.id.w_root, selfIntent(ctx, LatencyWidget::class.java, ACTION, 1))
            mgr.updateAppWidget(id, v)
        }

        fun renderAll(ctx: Context, busy: Boolean) { val m = AppWidgetManager.getInstance(ctx); ids(ctx, LatencyWidget::class.java).forEach { render(ctx, m, it, busy) } }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) { appWidgetIds.forEach { render(ctx, mgr, it, false) } }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action != ACTION) return
        val pending = goAsync()
        renderAll(ctx, true)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snap = NetInfo.snapshot(ctx)
                val gw = snap.gateway?.hostAddress
                val res = listOf(async { gw?.let { probeMs(snap.network, it).first } }, async { probeMs(snap.network, "1.1.1.1").first }).awaitAll()
                prefs(ctx).edit().putFloat("router", res[0]?.toFloat() ?: -1f).putFloat("net", res[1]?.toFloat() ?: -1f).putLong("t", System.currentTimeMillis()).apply()
            } finally { renderAll(ctx, false); pending.finish() }
        }
    }
}

/** Wake-on-LAN widget: up to three favourites as buttons; sends the magic packet only on a tap. */
class WolWidget : AppWidgetProvider() {
    companion object {
        const val ACTION = "ch.rolfwalker.networkscan.widget.WAKE"
        private val SLOTS = listOf(R.id.w_wol1, R.id.w_wol2, R.id.w_wol3)

        fun render(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val favs = TabList(ctx, "wol").load()
            val v = RemoteViews(ctx.packageName, R.layout.widget_wol)
            SLOTS.forEachIndexed { i, slot ->
                val f = favs.getOrNull(i)
                if (f == null) v.setViewVisibility(slot, android.view.View.GONE)
                else {
                    v.setViewVisibility(slot, android.view.View.VISIBLE)
                    v.setTextViewText(slot, "⏻  ${f.first}")
                    v.setOnClickPendingIntent(slot, selfIntent(ctx, WolWidget::class.java, ACTION, 10 + i, f.second))
                }
            }
            v.setViewVisibility(R.id.w_wol_empty, if (favs.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE)
            v.setOnClickPendingIntent(R.id.w_wol_title, PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            mgr.updateAppWidget(id, v)
        }

        fun refreshAll(ctx: Context) { val m = AppWidgetManager.getInstance(ctx); ids(ctx, WolWidget::class.java).forEach { render(ctx, m, it) } }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) { appWidgetIds.forEach { render(ctx, mgr, it) } }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action != ACTION) return
        val mac = intent.getStringExtra("mac") ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val msg = Wol.send(ctx, mac)
                CoroutineScope(Dispatchers.Main).launch { Toast.makeText(ctx, msg.take(90), Toast.LENGTH_SHORT).show() }
            } finally { pending.finish() }
        }
    }
}
