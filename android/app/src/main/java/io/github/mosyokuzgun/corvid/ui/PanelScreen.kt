package io.github.mosyokuzgun.corvid.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.mosyokuzgun.corvid.CorvidApp
import org.json.JSONObject

/**
 * The whole panel, as in the browser, signed in with the app's session: everything the app
 * has no screen of its own for (channel wizard and settings, publications, system settings,
 * accounts, logs). [route] is the panel's address after "#", e.g. "/<channel>/edit".
 */
class PanelController {
    var webView: WebView? = null
    var canGoBack by mutableStateOf(false)

    fun open(base: String, route: String) {
        webView?.loadUrl("$base/ui/#$route")
    }
}

private const val PREFIX = "@@restreamer-ui@@"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PanelScreen(base: String, route: String, controller: PanelController, padding: PaddingValues, onFullscreen: (View?) -> Unit) {
    val context = LocalContext.current
    val session = (context.applicationContext as CorvidApp).session
    var progress by remember { mutableIntStateOf(0) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uris = if (r.resultCode == Activity.RESULT_OK) {
            WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data)
        } else null
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    // the panel's own sign-in: its refresh token and its language, before its script runs
    val boot = remember(base) {
        val token = JSONObject.quote(session.refreshToken)
        "try{localStorage.setItem('${PREFIX}token',$token);" +
            "if(!localStorage.getItem('${PREFIX}language'))localStorage.setItem('${PREFIX}language','tr');}catch(e){}"
    }

    BackHandler(enabled = controller.canGoBack) { controller.webView?.goBack() }
    // the panel shows stream keys and passwords: no screenshots, blank in the recent apps
    SecureWindow()

    Box(Modifier.fillMaxSize().padding(padding)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(android.graphics.Color.parseColor("#1B1C1E"))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = true
                    settings.allowFileAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    addJavascriptInterface(Downloads(ctx), "CorvidApp")

                    var booted = false
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        WebViewCompat.addDocumentStartJavaScript(this, boot, setOf(base))
                        booted = true
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url.toString()
                            if (url.startsWith(base)) return false
                            // links out of the panel (help, YouTube studio, ...) open in the browser
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                            } catch (_: Exception) {
                            }
                            return true
                        }

                        // the server's own certificate: go on only when it is the confirmed one
                        override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) {
                            val cert = error.certificate
                            val der = if (Build.VERSION.SDK_INT >= 29) cert.x509Certificate?.encoded
                            else android.net.http.SslCertificate.saveState(cert)?.getByteArray("x509-certificate")
                            val pin = session.pin
                            if (der != null && pin.isNotEmpty() && io.github.mosyokuzgun.corvid.data.Tls.fingerprint(der).equals(pin, true)) {
                                handler.proceed()
                            } else {
                                handler.cancel()
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            if (!booted) {
                                // older WebView: set the session, then load once more
                                booted = true
                                view.evaluateJavascript(boot) { view.reload() }
                            }
                            controller.canGoBack = view.canGoBack()
                        }

                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            controller.canGoBack = view.canGoBack()
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, p: Int) {
                            progress = p
                        }

                        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            return try {
                                pick.launch(params.createIntent())
                                true
                            } catch (_: Exception) {
                                fileCallback = null
                                false
                            }
                        }

                        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                            onFullscreen(view)
                        }

                        override fun onHideCustomView() {
                            onFullscreen(null)
                        }
                    }
                    // the panel saves files (diagnostics, exports) as blob: links: read them in the page
                    setDownloadListener { url, _, disposition, mime, _ ->
                        val name = Regex("filename=\"?([^\";]+)").find(disposition ?: "")?.groupValues?.get(1)
                            ?: url.substringAfterLast('/').substringBefore('?').ifEmpty { "corvid" }
                        if (url.startsWith("blob:")) {
                            evaluateJavascript(
                                "(async()=>{const b=await (await fetch(${JSONObject.quote(url)})).blob();" +
                                    "const r=new FileReader();r.onload=()=>CorvidApp.save(r.result,${JSONObject.quote(name)},b.type||${JSONObject.quote(mime ?: "")});" +
                                    "r.readAsDataURL(b);})()",
                                null,
                            )
                        } else {
                            try {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            } catch (_: Exception) {
                            }
                        }
                    }
                    controller.webView = this
                    loadUrl("$base/ui/#$route")
                }
            },
            onRelease = {
                if (controller.webView === it) controller.webView = null
                it.destroy()
            },
        )
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            )
        }
    }

    // a route asked for from another screen while the panel is already open
    LaunchedEffect(route) {
        val wv = controller.webView ?: return@LaunchedEffect
        if (!wv.url.orEmpty().endsWith("#$route")) controller.open(base, route)
    }

    DisposableEffect(Unit) {
        onDispose { fileCallback?.onReceiveValue(null) }
    }
}

/** While on screen: no screenshots or screen recording, content hidden in the recent apps. */
@Composable
fun SecureWindow() {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(Unit) {
        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Files the panel saves, into Downloads. */
private class Downloads(private val context: Context) {
    @JavascriptInterface
    fun save(dataUrl: String, name: String, mime: String) {
        val ok = try {
            val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime.ifEmpty { "application/octet-stream" })
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                uri != null && context.contentResolver.openOutputStream(uri)?.use { it.write(bytes); true } == true
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                java.io.File(dir, name).writeBytes(bytes)
                true
            }
        } catch (_: Exception) {
            false
        }
        android.os.Handler(context.mainLooper).post {
            Toast.makeText(context, if (ok) "İndirilenler'e kaydedildi: $name" else "Kaydedilemedi: $name", Toast.LENGTH_LONG).show()
        }
    }
}

/** A full-screen video of the panel (the preview's full-screen button). */
fun showFullscreen(activity: Activity, view: View?, holder: FrameLayout?): FrameLayout? {
    val decor = activity.window.decorView as ViewGroup
    holder?.let { decor.removeView(it) }
    if (view == null) return null
    return FrameLayout(activity).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        decor.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
}
