package com.chanuka.fitch.share

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.chanuka.fitch.MainActivity
import com.chanuka.fitch.Repo
import com.chanuka.fitch.auth.SignInActivity
import com.chanuka.fitch.ui.sheet.DownloadSheet
import com.chanuka.fitch.ui.sheet.PopupSurface
import com.chanuka.fitch.ui.sheet.SheetModel
import com.chanuka.fitch.ui.theme.FitchTheme

/**
 * Share → Fitch. A see-through window, so the app you shared from stays behind the popup.
 * Only plain text is accepted, and only the first https link in it is used.
 */
class ShareActivity : FragmentActivity() {
    private val unlocked = mutableStateOf(false)
    private lateinit var model: SheetModel
    private var sharedText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = Repo.get(this)
        model = SheetModel(repo, lifecycleScope)
        sharedText = readText(intent)
        val needsLock = repo.prefs.settings.value.lock && MainActivity.canLock(this)
        if (needsLock) askUnlock() else { unlocked.value = true; model.load(sharedText) }

        setContent {
            FitchTheme {
                val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                // Asked only after unlocking: the permission question would otherwise cancel the
                // fingerprint prompt, and the popup closed before it showed (fresh install).
                if (unlocked.value) LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@ShareActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                if (unlocked.value) {
                    PopupSurface(onDismiss = ::close) {
                        DownloadSheet(
                            model = model,
                            onClose = ::close,
                            onSignIn = { site -> startActivity(SignInActivity.intent(this@ShareActivity, site)); pendingRetry = true },
                            autoCloseWhenDone = true,
                        )
                    }
                }
            }
        }
    }

    private var pendingRetry = false

    override fun onResume() {
        super.onResume()
        // Back from signing in: read the link again with the new session.
        if (pendingRetry) { pendingRetry = false; if (unlocked.value) model.retry() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedText = readText(intent)
        if (unlocked.value) model.load(sharedText)
    }

    private fun readText(intent: Intent?): String? =
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true)
            intent.getStringExtra(Intent.EXTRA_TEXT)?.take(4000)
        else null

    private fun askUnlock() {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlocked.value = true
                model.load(sharedText)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (!MainActivity.canLock(this@ShareActivity)) { unlocked.value = true; model.load(sharedText) } else finish()
            }
        })
        runCatching { prompt.authenticate(MainActivity.promptInfo()) }.onFailure { finish() }
    }

    private fun close() {
        if (::model.isInitialized) model.close()
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out)
    }
}
