package ch.rolfwalker.networkscan.tools

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Reads the certificate chain of a TLS server (trust-all handshake) and validates it separately against the system store. */
object Certs {
    class Cert(
        val cn: String, val subject: String, val issuerCn: String, val issuer: String, val from: Date, val to: Date,
        val san: List<String>, val sigAlg: String, val key: String,
    ) {
        val daysLeft: Long get() = TimeUnit.MILLISECONDS.toDays(to.time - System.currentTimeMillis())
    }

    class Result(val host: String, val port: Int, val protocol: String, val cipher: String, val trusted: Boolean, val trustNote: String, val hostOk: Boolean, val chain: List<Cert>, val ms: Double)

    private fun cn(dn: String) = Regex("CN=((?:[^,\\\\]|\\\\.)+)").find(dn)?.groupValues?.get(1)?.replace("\\", "") ?: dn.substringAfter("O=", dn).substringBefore(',')

    fun fmt(d: Date): String = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMAN).format(d)

    private fun X509Certificate.toCert(): Cert {
        val sans = runCatching { subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() } }.getOrNull().orEmpty()
        val bits = when (val k = publicKey) {
            is java.security.interfaces.RSAPublicKey -> "RSA ${k.modulus.bitLength()} Bit"
            is java.security.interfaces.ECPublicKey -> "EC ${k.params.order.bitLength()} Bit"
            else -> k.algorithm
        }
        val s = subjectX500Principal.name; val i = issuerX500Principal.name
        return Cert(cn(s), s, cn(i), i, notBefore, notAfter, sans, sigAlgName, bits)
    }

    suspend fun check(net: Network?, host: String, port: Int = 443): Result = withContext(Dispatchers.IO) {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustAll), null) }
        val raw = (net?.socketFactory ?: SocketFactory.getDefault()).createSocket()
        val t0 = System.nanoTime()
        try {
            raw.connect(InetSocketAddress(host, port), 6000)
            raw.soTimeout = 8000
            val ssl = ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            ssl.startHandshake()
            val ms = (System.nanoTime() - t0) / 1e6
            val s = ssl.session
            val chain = s.peerCertificates.filterIsInstance<X509Certificate>()
            val hostOk = HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s)
            var trusted = true; var note = "Von einer Zertifizierungsstelle des Systems beglaubigt"
            try {
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
                (tmf.trustManagers.first { it is X509TrustManager } as X509TrustManager).checkServerTrusted(chain.toTypedArray(), "RSA")
            } catch (e: CertificateException) {
                trusted = false; note = e.message?.lineSequence()?.firstOrNull().orEmpty().ifBlank { "Kette nicht vertrauenswürdig" }
            }
            Result(host, port, s.protocol, s.cipherSuite, trusted, note, hostOk, chain.map { it.toCert() }, ms)
        } finally { runCatching { raw.close() } }
    }
}
