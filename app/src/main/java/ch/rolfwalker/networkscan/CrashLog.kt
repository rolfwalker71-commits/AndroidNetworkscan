package ch.rolfwalker.networkscan

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Keeps the last fatal exception (and the last breadcrumbs before it) in a file, so the next start can show it.
 * The app is a probe that runs against OS behaviour we cannot reproduce here (Android 17), so a crash must leave a trace.
 */
object CrashLog {
    private val crumbs = ArrayDeque<String>()
    private var file: File? = null
    private val stamp get() = SimpleDateFormat("HH:mm:ss.SSS", Locale.GERMAN)

    fun install(ctx: Context) {
        val f = File(ctx.filesDir, "last_crash.txt")
        file = f
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                f.writeText(buildString {
                    appendLine("Netzwerkscan ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    appendLine("Absturz ${SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMAN).format(Date())} im Thread «${t.name}»")
                    synchronized(crumbs) {
                        if (crumbs.isNotEmpty()) { appendLine(); appendLine("Zuletzt:"); crumbs.forEach { appendLine("  $it") } }
                    }
                    appendLine()
                    append(android.util.Log.getStackTraceString(e))
                })
            }
            previous?.uncaughtException(t, e)
        }
    }

    fun crumb(text: String) {
        synchronized(crumbs) {
            crumbs.addLast("${stamp.format(Date())} $text")
            while (crumbs.size > 30) crumbs.removeFirst()
        }
    }

    fun last(): String? = file?.takeIf { it.exists() }?.readText()

    fun clear() { file?.delete() }
}
