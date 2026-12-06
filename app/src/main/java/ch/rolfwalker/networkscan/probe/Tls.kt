package ch.rolfwalker.networkscan.probe

import android.content.SharedPreferences
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/**
 * Trust-on-first-use for the router's self-signed certificate: the SHA-256 of the leaf certificate is stored per
 * host:port on first contact and must match afterwards. Together with a hostname check that accepts any name
 * (the certificate is not issued for the IP) this is what the Fritz!Box needs; a changed certificate is rejected.
 */
class TofuTrust(private val prefs: SharedPreferences, private val key: String) : X509TrustManager {
    var fingerprint: String? = null
        private set
    var pinnedNew = false
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
        if (chain.isEmpty()) throw CertificateException("Leere Zertifikatskette")
        val fp = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded).joinToString(":") { "%02X".format(it) }
        fingerprint = fp
        val saved = prefs.getString(key, null)
        if (saved == null) {
            prefs.edit().putString(key, fp).apply()
            pinnedNew = true
        } else if (saved != fp) {
            throw CertificateException("Zertifikat von $key hat sich geändert (gemerkt ${saved.take(8)}…, jetzt ${fp.take(8)}…). «Zertifikat vergessen» wählen, falls die Änderung gewollt ist.")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String?) = throw CertificateException("kein Client-Zertifikat")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/** HTTP Digest (RFC 7616 subset: MD5 or SHA-256, qop=auth) as used by TR-064. Credentials never leave the TLS connection. */
class DigestAuthenticator(private val user: String, private val pass: String) : Authenticator {
    private val rnd = SecureRandom()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.header("Authorization") != null) return null   // already tried: credentials are wrong
        val header = response.headers("WWW-Authenticate").firstOrNull { it.startsWith("Digest", ignoreCase = true) } ?: return null
        val p = PARAM.findAll(header.substring(6)).associate { it.groupValues[1].lowercase() to (it.groups[2]?.value ?: it.groupValues[3]) }
        val realm = p["realm"] ?: return null
        val nonce = p["nonce"] ?: return null
        val alg = (p["algorithm"] ?: "MD5").uppercase()
        val md = if (alg.startsWith("SHA-256")) "SHA-256" else "MD5"
        fun h(s: String) = MessageDigest.getInstance(md).digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        val url = response.request.url
        val uri = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
        val ha1 = h("$user:$realm:$pass")
        val ha2 = h("${response.request.method}:$uri")
        val useQop = p["qop"]?.split(',')?.any { it.trim() == "auth" } == true
        val cnonce = ByteArray(8).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val nc = "00000001"
        val resp = if (useQop) h("$ha1:$nonce:$nc:$cnonce:auth:$ha2") else h("$ha1:$nonce:$ha2")

        val auth = buildString {
            append("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$resp\"")
            append(", algorithm=${if (md == "MD5") "MD5" else "SHA-256"}")
            p["opaque"]?.let { append(", opaque=\"$it\"") }
            if (useQop) append(", qop=auth, nc=$nc, cnonce=\"$cnonce\"")
        }
        return response.request.newBuilder().header("Authorization", auth).build()
    }

    private companion object {
        val PARAM = Regex("(\\w+)=(?:\"([^\"]*)\"|([^,\\s]*))")
    }
}
