package cz.mares.ceskekarty

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential

private tailrec fun Context.rozbalAktivitu(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.rozbalAktivitu()
    else -> null
}

@Composable
actual fun rememberCredentialBridge(): CredentialBridge {
    val context = LocalContext.current
    val activity = remember(context) { context.rozbalAktivitu() }
    return remember(activity) {
        object : CredentialBridge {
            override val isSupported: Boolean = activity != null

            override suspend fun saveCredentials(username: String, secret: String) {
                val act = activity ?: return
                val cisteJmeno = username.trim()
                val cisteHeslo = secret.trim()
                if (cisteJmeno.isEmpty() || cisteHeslo.isEmpty()) return
                try {
                    val manager = CredentialManager.create(act)
                    manager.createCredential(
                        act,
                        CreatePasswordRequest(cisteJmeno, cisteHeslo)
                    )
                } catch (_: Throwable) {
                }
            }

            override suspend fun loadCredentials(): Pair<String, String>? {
                val act = activity ?: return null
                return try {
                    val manager = CredentialManager.create(act)
                    val request = GetCredentialRequest(listOf(GetPasswordOption()))
                    val result = manager.getCredential(act, request)
                    val cred = result.credential
                    if (cred is PasswordCredential) {
                        cred.id to cred.password
                    } else {
                        null
                    }
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }
}
