package io.github.mosyokuzgun.corvid.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** code: HTTP status, -1 no connection, -2 the server's certificate is not the confirmed one (message: the one seen). */
class ApiException(val code: Int, message: String) : Exception(message)

/**
 * The Corvid (datarhei core) HTTP API: /api/login, /api/v3/... with a bearer token. An expired
 * access token is renewed with the refresh token once; when that fails too, [onSignedOut] is
 * called and the app shows the sign-in again.
 */
class Api(
    baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
) {
    val base: String = normalizeBase(baseUrl)

    @Volatile var accessToken: String = ""
    @Volatile var refreshToken: String = ""
    var onTokens: (access: String, refresh: String) -> Unit = { _, _ -> }
    var onSignedOut: () -> Unit = {}

    private val refreshLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private val JSON = "application/json".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS) // the check before broadcasts takes a few seconds
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        /** "192.168.1.5:4501", "http://host:4501/ui/" → "http://host:4501". */
        fun normalizeBase(input: String): String {
            var s = input.trim()
            if (s.isEmpty()) return s
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
            val url = s.toHttpUrlOrNull() ?: return s.trimEnd('/')
            val default = (url.scheme == "http" && url.port == 80) || (url.scheme == "https" && url.port == 443)
            return url.scheme + "://" + url.host + (if (default) "" else ":" + url.port)
        }
    }

    val host: String get() = base.toHttpUrlOrNull()?.host ?: ""
    val port: Int get() = base.toHttpUrlOrNull()?.port ?: 80
    val secure: Boolean get() = base.startsWith("https://")
    val http: OkHttpClient get() = client

    suspend fun login(username: String, password: String) {
        val body = buildJsonObject {
            put("username", username)
            put("password", password)
        }
        val res = raw("POST", "/api/login", body.toString(), token = "")
        accessToken = res["access_token"].str()
        refreshToken = res["refresh_token"].str()
        if (accessToken.isEmpty()) throw ApiException(401, "no token")
        onTokens(accessToken, refreshToken)
    }

    private suspend fun refresh(): Boolean = refreshLock.withLock {
        if (refreshToken.isEmpty()) return false
        return try {
            val res = raw("GET", "/api/login/refresh", null, token = refreshToken)
            val t = res["access_token"].str()
            if (t.isEmpty()) return false
            accessToken = t
            onTokens(accessToken, refreshToken)
            true
        } catch (e: ApiException) {
            false
        }
    }

    suspend fun get(path: String): JsonElement = call("GET", path, null)
    suspend fun post(path: String, body: String? = null): JsonElement = call("POST", path, body ?: "")
    suspend fun put(path: String, body: String): JsonElement = call("PUT", path, body)
    suspend fun delete(path: String): JsonElement = call("DELETE", path, null)

    private suspend fun call(method: String, path: String, body: String?): JsonElement {
        val used = accessToken
        try {
            return raw(method, path, body, used)
        } catch (e: ApiException) {
            if (e.code != 401) throw e
        }
        // another call may have renewed it meanwhile
        if (accessToken != used || refresh()) {
            try {
                return raw(method, path, body, accessToken)
            } catch (e: ApiException) {
                if (e.code != 401) throw e
            }
        }
        onSignedOut()
        throw ApiException(401, "signed out")
    }

    private suspend fun raw(method: String, path: String, body: String?, token: String): JsonElement =
        withContext(Dispatchers.IO) {
            val b = Request.Builder().url(base + path)
            if (token.isNotEmpty()) b.header("Authorization", "Bearer $token")
            b.method(method, body?.toRequestBody(JSON))
            try {
                client.newCall(b.build()).execute().use { r ->
                    val text = r.body?.string() ?: ""
                    if (!r.isSuccessful) {
                        val msg = try {
                            val e = json.parseToJsonElement(text)
                            e["message"].str().ifEmpty { e["details"].arr().joinToString { it.str() } }
                        } catch (_: Exception) {
                            ""
                        }
                        throw ApiException(r.code, msg.ifEmpty { r.message.ifEmpty { "HTTP ${r.code}" } })
                    }
                    if (text.isBlank()) JsonNull else try {
                        json.parseToJsonElement(text)
                    } catch (_: Exception) {
                        JsonNull
                    }
                }
            } catch (e: IOException) {
                var c: Throwable? = e
                while (c != null) {
                    if (c is Tls.PinMismatch) throw ApiException(-2, c.seen)
                    c = c.cause
                }
                throw ApiException(-1, e.message ?: "network error")
            }
        }
}
