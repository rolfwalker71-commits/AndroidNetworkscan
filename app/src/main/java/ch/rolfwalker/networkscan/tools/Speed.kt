package ch.rolfwalker.networkscan.tools

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** Speed test against Cloudflare's public test endpoints (speed.cloudflare.com); the server sees the own IP address. */
object Speed {
    private const val BASE = "https://speed.cloudflare.com"
    private val http: OkHttpClient by lazy { Web.client.newBuilder().readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build() }

    class Latency(val avg: Double, val jitter: Double)

    suspend fun latency(samples: Int = 8): Latency = withContext(Dispatchers.IO) {
        val ms = mutableListOf<Double>()
        repeat(samples) {
            coroutineContext.ensureActive()
            val t0 = System.nanoTime()
            http.newCall(Request.Builder().url("$BASE/__down?bytes=0").build()).execute().use { it.body.bytes() }
            ms += (System.nanoTime() - t0) / 1e6
        }
        val use = if (ms.size > 2) ms.drop(1) else ms
        val avg = use.average()
        Latency(avg, use.map { kotlin.math.abs(it - avg) }.average())
    }

    /** Runs [parallel] transfers for [seconds]; [onSample] gets the rate in Mbit/s about every 250 ms. Returns the steady-state average. */
    private suspend fun transfer(seconds: Int, parallel: Int, onSample: (Double) -> Unit, worker: suspend (AtomicLong) -> Unit): Double = coroutineScope {
        val bytes = AtomicLong(0)
        val jobs = List(parallel) { launch(Dispatchers.IO) { try { worker(bytes) } catch (e: CancellationException) { throw e } catch (_: Exception) { } } }
        val t0 = System.nanoTime(); var last = 0L; var lastT = t0
        var steadyStartBytes = -1L; var steadyStartT = 0L
        var ema = 0.0
        while ((System.nanoTime() - t0) / 1e9 < seconds) {
            delay(250)
            val now = System.nanoTime(); val b = bytes.get()
            val inst = (b - last) * 8 / 1e6 / ((now - lastT) / 1e9)
            ema = if (ema == 0.0) inst else ema * 0.6 + inst * 0.4
            onSample(ema)
            last = b; lastT = now
            if (steadyStartBytes < 0 && (now - t0) / 1e9 >= 1.5) { steadyStartBytes = b; steadyStartT = now }
        }
        val endB = bytes.get(); val endT = System.nanoTime()
        jobs.forEach { it.cancel() }
        if (steadyStartBytes < 0) (endB * 8 / 1e6) / ((endT - t0) / 1e9)
        else ((endB - steadyStartBytes) * 8 / 1e6) / ((endT - steadyStartT) / 1e9)
    }

    suspend fun download(seconds: Int = 8, onSample: (Double) -> Unit): Double = transfer(seconds, 4, onSample) { counter ->
        val buf = ByteArray(65536)
        while (coroutineContext.isActiveCompat()) {
            http.newCall(Request.Builder().url("$BASE/__down?bytes=25000000").build()).execute().use { r ->
                val src = r.body.source()
                while (true) { coroutineContext.ensureActive(); val n = src.read(buf); if (n < 0) break; counter.addAndGet(n.toLong()) }
            }
        }
    }

    suspend fun upload(seconds: Int = 8, onSample: (Double) -> Unit): Double = transfer(seconds, 3, onSample) { counter ->
        val chunk = ByteArray(32768) { (it * 31).toByte() }
        while (coroutineContext.isActiveCompat()) {
            val body = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = 8_000_000L
                override fun writeTo(sink: BufferedSink) {
                    var left = 8_000_000L
                    while (left > 0) { val n = minOf(left, chunk.size.toLong()).toInt(); sink.write(chunk, 0, n); counter.addAndGet(n.toLong()); left -= n }
                }
            }
            http.newCall(Request.Builder().url("$BASE/__up").post(body).build()).execute().use { it.body.bytes() }
        }
    }

    private fun kotlin.coroutines.CoroutineContext.isActiveCompat() = this[kotlinx.coroutines.Job]?.isActive != false

    // history of the last measurements: "timestamp;down;up;ping" per line
    class Entry(val time: Long, val down: Double, val up: Double, val ping: Double)

    fun history(ctx: Context): List<Entry> =
        ctx.getSharedPreferences("speed", Context.MODE_PRIVATE).getString("h", "").orEmpty().lines().mapNotNull { l ->
            val p = l.split(';'); if (p.size != 4) null else runCatching { Entry(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble()) }.getOrNull()
        }

    fun save(ctx: Context, e: Entry) {
        val all = (history(ctx) + e).takeLast(12)
        ctx.getSharedPreferences("speed", Context.MODE_PRIVATE).edit().putString("h", all.joinToString("\n") { "${it.time};${it.down};${it.up};${it.ping}" }).apply()
    }
}
