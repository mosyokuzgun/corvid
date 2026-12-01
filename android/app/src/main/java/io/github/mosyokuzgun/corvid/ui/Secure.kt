package io.github.mosyokuzgun.corvid.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** The phone's fingerprint/face or its screen lock, before something sensitive. */
object Auth {
    private const val KINDS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /** Whether the phone has a screen lock the app can ask for. */
    fun available(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(KINDS) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Asks for the fingerprint or screen lock; [ok] after it was given. On a phone without a
     * screen lock there is nothing to ask for, and [ok] is called right away.
     */
    fun ask(activity: FragmentActivity, title: String, ok: () -> Unit, cancelled: () -> Unit = {}) {
        if (!available(activity)) {
            ok()
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = ok()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = cancelled()
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(KINDS)
            .build()
        prompt.authenticate(info)
    }
}

/** Copies a key: marked as sensitive (not shown in the clipboard preview) and gone after 45 s. */
fun copySecret(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    if (Build.VERSION.SDK_INT >= 24) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(context, "Kopyalandı; 45 sn sonra panodan silinecek.", Toast.LENGTH_SHORT).show()
    Handler(Looper.getMainLooper()).postDelayed({
        try {
            val now = cm.primaryClip?.getItemAt(0)?.text?.toString()
            if (now == text) {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (_: Exception) {
        }
    }, 45_000)
}

/** A key or password: dots until shown (after the fingerprint/screen lock), with a copy button. */
@Composable
fun SecretValue(label: String, value: String, empty: String = "Yok") {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(1f)) {
            Muted(label)
            Text(
                when {
                    value.isEmpty() -> empty
                    shown -> value
                    else -> "•".repeat(12)
                },
                fontFamily = if (shown && value.isNotEmpty()) FontFamily.Monospace else FontFamily.Default,
                style = MaterialTheme.typography.bodyLarge,
                color = if (value.isEmpty()) Tally.faultText else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (value.isNotEmpty()) {
            IconButton(onClick = {
                if (shown) shown = false
                else (context as? FragmentActivity)?.let { Auth.ask(it, "$label göster", { shown = true }) } ?: run { shown = true }
            }) {
                Icon(if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, contentDescription = if (shown) "Gizle" else "Göster")
            }
            IconButton(onClick = {
                (context as? FragmentActivity)?.let { Auth.ask(it, "$label kopyala", { copySecret(context, label, value) }) }
                    ?: copySecret(context, label, value)
            }) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Kopyala")
            }
        }
    }
}
