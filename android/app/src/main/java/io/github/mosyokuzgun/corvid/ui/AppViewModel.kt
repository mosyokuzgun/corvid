package io.github.mosyokuzgun.corvid.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.mosyokuzgun.corvid.CorvidApp
import io.github.mosyokuzgun.corvid.data.Api
import io.github.mosyokuzgun.corvid.data.ApiException
import io.github.mosyokuzgun.corvid.data.Channel
import io.github.mosyokuzgun.corvid.data.Corvid
import io.github.mosyokuzgun.corvid.data.Tls
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The server's identity, to be confirmed before signing in: its certificate fingerprint (to
 * compare with the panel), or null when the server cannot encrypt (Corvid before 1.10).
 */
data class Trust(
    val host: String,
    val port: Int,
    val fingerprint: String?,
    /** a fingerprint was confirmed for this server before, and this is another one */
    val changed: Boolean,
    internal val user: String,
    internal val pass: String,
    internal val remember: Boolean,
)

/** Sign-in state and the channel list, shared by all screens. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val corvidApp = app as CorvidApp
    private val session = corvidApp.session

    /** null: not decided yet (resuming), false: show the sign-in, true: signed in */
    var signedIn by mutableStateOf<Boolean?>(null)
        private set
    var corvid by mutableStateOf<Corvid?>(null)
        private set
    var channels by mutableStateOf<List<Channel>>(emptyList())
        private set
    var loadError by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var loginError by mutableStateOf("")
        private set
    var trust by mutableStateOf<Trust?>(null)
        private set

    /** the certificate is no longer the confirmed one: everything stops until signing in again */
    var certificateChanged by mutableStateOf("")
        private set

    val savedServer: String get() = session.server
    val savedUser: String get() = session.username
    val secure: Boolean get() = corvid?.api?.secure == true
    val fingerprint: String get() = session.pin

    init {
        resume()
    }

    private fun newApi(base: String, pin: String): Api {
        val client = Tls.client(pin)
        corvidApp.http = client
        return Api(base, client).also { api ->
            api.onTokens = { a, r ->
                session.accessToken = a
                session.refreshToken = r
            }
            api.onSignedOut = {
                // the refresh token ran out: sign in again with the kept password, if any
                viewModelScope.launch { if (!silentLogin()) signedIn = false }
            }
        }
    }

    private suspend fun silentLogin(): Boolean {
        val pass = session.password
        val c = corvid ?: return false
        if (pass.isEmpty()) return false
        return try {
            c.api.login(session.username, pass)
            true
        } catch (_: ApiException) {
            false
        }
    }

    private fun resume() {
        if (session.server.isEmpty() || (session.refreshToken.isEmpty() && session.password.isEmpty())) {
            signedIn = false
            return
        }
        viewModelScope.launch {
            val api = newApi(session.server, session.pin)
            api.accessToken = session.accessToken
            api.refreshToken = session.refreshToken
            val c = Corvid(api)
            corvid = c
            try {
                if (api.refreshToken.isEmpty()) api.login(session.username, session.password)
                c.loadMe()
                signedIn = true
                reload()
            } catch (e: ApiException) {
                when {
                    e.code == -2 -> {
                        certificateChanged = e.message ?: ""
                        signedIn = false
                    }
                    // offline: still go in, the screens say the server cannot be reached
                    e.code == -1 -> {
                        signedIn = true
                        loadError = describe(e)
                    }
                    silentLogin() -> {
                        try {
                            c.loadMe()
                        } catch (_: ApiException) {
                        }
                        signedIn = true
                        reload()
                    }
                    else -> signedIn = false
                }
            }
        }
    }

    /** First step: find out who the server is; the sign-in goes on after [accept]. */
    fun signIn(server: String, user: String, pass: String, remember: Boolean) {
        loginError = ""
        val url = Api.normalizeBase(server).toHttpUrlOrNull()
        if (url == null) {
            loginError = "Adres anlaşılmadı. Örnek: 192.168.1.10:4501"
            return
        }
        busy = true
        viewModelScope.launch {
            try {
                val seen = Tls.probe(url.host, url.port)
                val sameServer = session.server.toHttpUrlOrNull()?.let { it.host == url.host && it.port == url.port } == true
                val known = if (sameServer) session.pin else ""
                if (seen != null && seen.equals(known, ignoreCase = true)) {
                    finish("https://${url.host}:${url.port}", seen, user, pass, remember)
                } else {
                    trust = Trust(url.host, url.port, seen, known.isNotEmpty() && seen != null, user, pass, remember)
                }
            } catch (e: ApiException) {
                loginError = "Sunucuya ulaşılamadı. Adresi (ör. 192.168.1.10:4501) ve telefonun ağını kontrol edin."
            } finally {
                busy = false
            }
        }
    }

    fun accept() {
        val t = trust ?: return
        trust = null
        busy = true
        viewModelScope.launch {
            try {
                if (t.fingerprint != null) finish("https://${t.host}:${t.port}", t.fingerprint, t.user, t.pass, t.remember)
                else finish("http://${t.host}:${t.port}", "", t.user, t.pass, t.remember)
            } finally {
                busy = false
            }
        }
    }

    fun reject() {
        trust = null
    }

    private suspend fun finish(base: String, pin: String, user: String, pass: String, remember: Boolean) {
        val api = newApi(base, pin)
        val c = Corvid(api)
        try {
            api.login(user.trim(), pass)
            c.loadMe()
            session.server = api.base
            session.pin = pin
            session.username = user.trim()
            session.password = if (remember) pass else ""
            corvid = c
            certificateChanged = ""
            signedIn = true
            loadError = ""
            reload()
        } catch (e: ApiException) {
            loginError = when (e.code) {
                401, 403 -> "Kullanıcı adı ya da şifre yanlış."
                -1 -> "Sunucuya ulaşılamadı. Adresi (ör. 192.168.1.10:4501) ve telefonun ağını kontrol edin."
                -2 -> "Sunucunun sertifikası bağlantı sırasında değişti. Yeniden deneyin."
                else -> "Giriş olmadı: ${e.message}"
            }
        }
    }

    fun signOut() {
        corvidApp.publisher.stop()
        session.signOut()
        corvid = null
        channels = emptyList()
        signedIn = false
    }

    fun reload() {
        val c = corvid ?: return
        viewModelScope.launch {
            try {
                channels = c.channels()
                loadError = ""
            } catch (e: ApiException) {
                if (e.code == -2) {
                    certificateChanged = e.message ?: ""
                    signedIn = false
                }
                loadError = describe(e)
            }
        }
    }

    companion object {
        fun describe(e: ApiException): String = when (e.code) {
            -1 -> "Sunucuya ulaşılamıyor."
            -2 -> "Sunucunun sertifikası onayladığınız sertifika değil. Bağlantı kesildi."
            401 -> "Oturum kapandı; yeniden giriş yapın."
            403 -> "Bu hesabın buna yetkisi yok."
            else -> e.message ?: "Hata ${e.code}"
        }
    }
}
