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
import kotlinx.coroutines.launch

/** Sign-in state and the channel list, shared by all screens. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val session = (app as CorvidApp).session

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

    val savedServer: String get() = session.server
    val savedUser: String get() = session.username
    val hasSavedPassword: Boolean get() = session.password.isNotEmpty()

    init {
        resume()
    }

    private fun newApi(server: String): Api = Api(server).also { api ->
        api.onTokens = { a, r ->
            session.accessToken = a
            session.refreshToken = r
        }
        api.onSignedOut = {
            // the refresh token ran out: sign in again with the kept password, if any
            viewModelScope.launch { if (!silentLogin()) signedIn = false }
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
            val api = newApi(session.server)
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
                // offline: still go in, the screens say the server cannot be reached
                if (e.code == -1) {
                    signedIn = true
                    loadError = describe(e)
                } else if (silentLogin()) {
                    try {
                        c.loadMe()
                    } catch (_: ApiException) {
                    }
                    signedIn = true
                    reload()
                } else {
                    signedIn = false
                }
            }
        }
    }

    fun signIn(server: String, user: String, pass: String, remember: Boolean, done: (String) -> Unit) {
        busy = true
        viewModelScope.launch {
            val api = newApi(server)
            val c = Corvid(api)
            try {
                api.login(user.trim(), pass)
                c.loadMe()
                session.server = api.base
                session.username = user.trim()
                session.password = if (remember) pass else ""
                corvid = c
                signedIn = true
                loadError = ""
                reload()
                done("")
            } catch (e: ApiException) {
                done(
                    when (e.code) {
                        401, 403 -> "Kullanıcı adı ya da şifre yanlış."
                        -1 -> "Sunucuya ulaşılamadı. Adresi (ör. 192.168.1.10:4501) ve telefonun ağını kontrol edin."
                        else -> "Giriş olmadı: ${e.message}"
                    }
                )
            } finally {
                busy = false
            }
        }
    }

    fun signOut() {
        getApplication<CorvidApp>().publisher.stop()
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
                loadError = describe(e)
            }
        }
    }

    companion object {
        fun describe(e: ApiException): String = when (e.code) {
            -1 -> "Sunucuya ulaşılamıyor."
            401 -> "Oturum kapandı; yeniden giriş yapın."
            403 -> "Bu hesabın buna yetkisi yok."
            else -> e.message ?: "Hata ${e.code}"
        }
    }
}
