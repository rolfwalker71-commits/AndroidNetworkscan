package ch.rolfwalker.networkscan.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/** Requests a URL and follows redirects by hand so every hop (status, time) is visible. */
object HttpCheck {
    class Hop(val url: String, val code: Int, val message: String, val ms: Double, val location: String?)
    class Phases(val dns: Double, val connect: Double, val tls: Double, val wait: Double, val total: Double)
    class Result(val hops: List<Hop>, val headers: List<Pair<String, String>>, val protocol: String, val bytes: Long, val phases: Phases?, val error: String?)

    fun normalize(input: String): String {
        val t = input.trim()
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
    }

    suspend fun check(input: String, method: String, lenientTls: Boolean): Result = withContext(Dispatchers.IO) {
        var dns = 0.0; var connect = 0.0; var tls = 0.0; var wait = 0.0
        var t = 0L; var dnsT = 0L; var conT = 0L; var tlsT = 0L; var reqT = 0L
        val listener = object : EventListener() {
            override fun callStart(call: Call) { t = System.nanoTime(); dns = 0.0; connect = 0.0; tls = 0.0 }
            override fun dnsStart(call: Call, domainName: String) { dnsT = System.nanoTime() }
            override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) { dns = (System.nanoTime() - dnsT) / 1e6 }
            override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) { conT = System.nanoTime() }
            override fun secureConnectStart(call: Call) { tlsT = System.nanoTime() }
            override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) { tls = (System.nanoTime() - tlsT) / 1e6 }
            override fun connectionAcquired(call: Call, connection: Connection) { connect = if (conT > 0) (System.nanoTime() - conT) / 1e6 - tls else 0.0 }
            override fun requestHeadersEnd(call: Call, request: Request) { reqT = System.nanoTime() }
            override fun responseHeadersStart(call: Call) { wait = (System.nanoTime() - reqT) / 1e6 }
        }
        val b = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).eventListener(listener)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS)
        if (lenientTls) {
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
                override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), null) }
            b.sslSocketFactory(ssl.socketFactory, tm).hostnameVerifier { _, _ -> true }
        }
        val client = b.build()
        var url = normalize(input)
        val hops = mutableListOf<Hop>()
        var headers = emptyList<Pair<String, String>>(); var proto = ""; var bytes = 0L; var phases: Phases? = null
        try {
            repeat(10) {
                val t0 = System.nanoTime()
                val req = Request.Builder().url(url).method(method, null).header("User-Agent", "Netzwerkscan").build()
                client.newCall(req).execute().use { r ->
                    val ms = (System.nanoTime() - t0) / 1e6
                    val loc = r.header("Location")?.let { runCatching { r.request.url.resolve(it)?.toString() }.getOrNull() ?: it }
                    hops += Hop(url, r.code, r.message, ms, loc)
                    headers = r.headers.map { it.first to it.second }
                    proto = when (r.protocol) { Protocol.HTTP_2 -> "HTTP/2"; Protocol.HTTP_1_1 -> "HTTP/1.1"; Protocol.HTTP_1_0 -> "HTTP/1.0"; else -> r.protocol.toString() }
                    if (r.isRedirect && loc != null) { url = loc; return@use }
                    bytes = if (method == "HEAD") (r.header("Content-Length")?.toLongOrNull() ?: 0) else r.body.bytes().size.toLong()
                    phases = Phases(dns, connect.coerceAtLeast(0.0), tls, wait, ms)
                    return@withContext Result(hops, headers, proto, bytes, phases, null)
                }
            }
            Result(hops, headers, proto, bytes, phases, "Zu viele Weiterleitungen (mehr als 10)")
        } catch (e: Exception) {
            Result(hops, headers, proto, bytes, phases, "${e.javaClass.simpleName}: ${e.message}")
        }
    }
}

/** Lines "key<TAB>value", used for the small lists of favourites and monitored targets. */
class TabList(private val ctx: android.content.Context, private val name: String) {
    private val prefs get() = ctx.getSharedPreferences("lists", android.content.Context.MODE_PRIVATE)
    fun load(default: List<Pair<String, String>> = emptyList()): List<Pair<String, String>> {
        val s = prefs.getString(name, null) ?: return default
        return s.lines().filter { it.isNotBlank() }.map { it.substringBefore('\t') to it.substringAfter('\t', "") }
    }
    fun save(items: List<Pair<String, String>>) { prefs.edit().putString(name, items.joinToString("\n") { "${it.first.replace('\t', ' ').replace('\n', ' ')}\t${it.second.replace('\t', ' ').replace('\n', ' ')}" }).apply() }
}
