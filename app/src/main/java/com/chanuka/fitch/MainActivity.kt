package com.chanuka.fitch

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.chanuka.fitch.auth.SignInActivity
import com.chanuka.fitch.ui.FitchApp
import com.chanuka.fitch.ui.LockScreen
import com.chanuka.fitch.ui.theme.FitchTheme

/**
 * FragmentActivity so the fingerprint prompt can show. With the lock on, Fitch locks when you
 * leave it for more than a minute, and asks again when you come back (from Tally).
 */
class MainActivity : FragmentActivity() {
    private val locked = mutableStateOf(false)
    private var prompting = false
    private var leftAt = 0L
    private val openPage = mutableStateOf<String?>(null)
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private fun lockOn() = Repo.get(this).prefs.settings.value.lock

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(OPEN)?.let { openPage.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locked.value = lockOn() && canLock(this)
        openPage.value = intent?.getStringExtra(OPEN)
        if (!locked.value) askNotifications()
        setContent {
            FitchTheme {
                if (locked.value) LockScreen(onUnlock = ::unlock)
                else FitchApp(openPage.value, onOpened = { openPage.value = null }, onSecure = ::secure)
            }
        }
    }

    /** Asked when Fitch is open and unlocked, so it never cancels the fingerprint prompt. */
    private var askedNotifications = false
    private fun askNotifications() {
        if (askedNotifications) return
        askedNotifications = true
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** Accounts and Settings can't be screenshotted and show blank in recent apps. */
    private fun secure(on: Boolean) {
        if (on) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onResume() {
        super.onResume()
        Repo.get(this).sessions.refresh()
        if (locked.value) unlock()
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        val away = if (leftAt > 0) SystemClock.elapsedRealtime() - leftAt else 0L
        if (away > 60_000 && lockOn() && canLock(this)) locked.value = true
        if (locked.value && !canLock(this)) locked.value = false
    }

    private fun unlock() {
        if (prompting) return
        prompting = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                locked.value = false
                askNotifications()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
                // No fingerprint or screen lock on the phone any more: don't shut you out of your own app.
                if (!canLock(this@MainActivity)) locked.value = false
            }
        })
        runCatching { prompt.authenticate(promptInfo()) }.onFailure { prompting = false }
    }

    companion object {
        const val OPEN = "open"
        private const val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

        fun promptInfo(): BiometricPrompt.PromptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Fitch")
            .setSubtitle("Use your fingerprint, face or phone PIN")
            .setAllowedAuthenticators(authenticators)
            .build()

        fun canLock(context: Context): Boolean =
            BiometricManager.from(context).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }
}
