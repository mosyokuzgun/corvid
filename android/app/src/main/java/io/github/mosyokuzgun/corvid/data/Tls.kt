package io.github.mosyokuzgun.corvid.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * HTTPS to Corvid with its own (self-signed) certificate: the app trusts exactly the certificate
 * whose fingerprint the user confirmed on the first connection (shown in the panel under
 * System → Server too). Any other certificate, also a "valid" one, is refused: nobody can sit in
 * between, not even with a certificate from a public authority.
 */
object Tls {
    fun fingerprint(der: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }

    fun fingerprint(cert: X509Certificate): String = fingerprint(cert.encoded)

    class PinMismatch(val seen: String) : CertificateException("certificate changed")

    private class Pinned(private val pin: String) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
            throw CertificateException("no client certificates")

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("no certificate")
            val seen = fingerprint(leaf)
            if (!seen.equals(pin, ignoreCase = true)) throw PinMismatch(seen)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    fun builder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS) // the check before broadcasts takes a few seconds
        .writeTimeout(15, TimeUnit.SECONDS)

    /** A client for this server: pinned when [pin] is set, plain HTTP otherwise. */
    fun client(pin: String): OkHttpClient {
        val b = builder()
        if (pin.isNotEmpty()) {
            val tm = Pinned(pin)
            val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
            // the certificate itself is the identity: the name or address in it does not matter
            b.sslSocketFactory(ctx.socketFactory, tm).hostnameVerifier { _, _ -> true }
        }
        return b.build()
    }

    /**
     * The fingerprint of the certificate the server presents on host:port, without sending
     * anything else; null when the server does not speak TLS (Corvid before 1.10).
     */
    suspend fun probe(host: String, port: Int): String? = withContext(Dispatchers.IO) {
        var seen: X509Certificate? = null
        val capture = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                seen = chain?.firstOrNull()
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(capture), null) }
        val socket = java.net.Socket()
        try {
            socket.connect(InetSocketAddress(host, port), 8000)
            socket.soTimeout = 8000
            val ssl = ctx.socketFactory.createSocket(socket, host, port, true) as SSLSocket
            ssl.use {
                it.startHandshake()
                seen?.let { c -> fingerprint(c) }
            }
        } catch (e: SSLException) {
            null
        } catch (e: java.io.IOException) {
            if (seen != null) fingerprint(seen!!) else throw ApiException(-1, e.message ?: "network error")
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }
}
