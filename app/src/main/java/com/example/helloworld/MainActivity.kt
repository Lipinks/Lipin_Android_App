package com.example.helloworld

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/**
 * The app's single screen. It asks for your fingerprint when the app opens, and again when
 * you come back after more than a minute away. Your phone's PIN or pattern works as a backup.
 * The Others page can turn this off.
 */
class MainActivity : FragmentActivity() {

    /** Fingerprint unlock is on (the switch in Others). */
    private var lockEnabled by mutableStateOf(true)

    private var unlockedNow by mutableStateOf(false)

    /**
     * Kept while the app is running, so turning the phone doesn't lock it. It isn't in the saved
     * state on purpose: Android hands that back after it has closed the app in the background,
     * however long ago, and the app would open without asking.
     */
    private val kept by lazy { ViewModelProvider(this)[LockState::class.java] }

    private var unlocked: Boolean
        get() = unlockedNow
        set(value) {
            unlockedNow = value
            kept.unlocked = value
        }
    private var lockMessage by mutableStateOf<String?>(null)
    /** True when the phone has no fingerprint or screen lock, so the app can't be locked. */
    private var canSkip by mutableStateOf(false)

    /** Why the fingerprint prompt is up, or null when it isn't. */
    private var asking: Ask? = null
    private var promptOnResume = true
    private var backgroundedAt = 0L

    /**
     * The only prompt, for opening the app and for turning the lock off. The library keeps one
     * callback per activity, so a second BiometricPrompt would take over this one's answers.
     */
    private lateinit var prompt: BiometricPrompt

    /** Tells Others how turning the lock off went. */
    private var onConfirmDone: ((String?) -> Unit)? = null

    internal val lockSettings = object : AppLockSettings {
        override val enabled: Boolean get() = lockEnabled
        override fun change(enabled: Boolean, onDone: (String?) -> Unit) = changeLock(enabled, onDone)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Draw behind the status and navigation bars; their icons follow light or dark mode.
        val clear = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        lockEnabled = AppSettings.isLockEnabled(this)
        // Stays unlocked on rotation, and always when the lock is off.
        unlocked = !lockEnabled || kept.unlocked
        promptOnResume = !unlocked
        hideFromRecents(lockEnabled)

        prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val asked = asking
                asking = null
                if (asked == Ask.TURN_OFF) {
                    saveLockEnabled(false)
                    finishConfirm("Fingerprint unlock is off. Lipin opens without asking.")
                } else {
                    lockMessage = null
                    unlocked = true
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val asked = asking
                asking = null
                val problem = when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON, BiometricPrompt.ERROR_CANCELED -> null
                    else -> errString.toString()
                }
                if (asked == Ask.TURN_OFF) {
                    finishConfirm(problem?.let { "Fingerprint unlock is still on. $it" })
                } else {
                    lockMessage = problem
                }
            }
        })

        setContent {
            RoutineTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // The pages are only there while it's unlocked, so nothing loads behind the lock and
                    // a dialog left open can't stay on top of it. The page you were on is kept for later.
                    val pages = rememberSaveableStateHolder()
                    if (unlocked) {
                        pages.SaveableStateProvider("pages") {
                            CompositionLocalProvider(LocalAppLock provides lockSettings) { RoutineApp() }
                        }
                    }
                    AnimatedVisibility(!unlocked, enter = EnterTransition.None, exit = fadeOut()) {
                        LockScreen(
                            message = lockMessage,
                            canSkip = canSkip,
                            onUnlock = ::authenticate,
                            onSkip = { unlocked = true },
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) backgroundedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        val away = if (backgroundedAt == 0L) 0L else SystemClock.elapsedRealtime() - backgroundedAt
        backgroundedAt = 0L
        if (lockEnabled && unlocked && away > RELOCK_AFTER_MS) {
            unlocked = false
            promptOnResume = true
        }
    }

    override fun onResume() {
        super.onResume()
        // Ask automatically once per lock. After you cancel, the Unlock button asks again.
        if (!unlocked && promptOnResume) {
            promptOnResume = false
            authenticate()
        }
    }

    /** Fingerprint, with the phone's PIN/pattern as a backup. Older Android versions need the "weak" class for that. */
    private val authenticators: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        }

    /** The switch in Others. Turning the lock on is instant; turning it off needs your fingerprint first. */
    private fun changeLock(enabled: Boolean, onDone: (String?) -> Unit) {
        if (enabled) {
            saveLockEnabled(true)
            onDone("Fingerprint unlock is on. Lipin will ask next time you open it.")
            return
        }
        if (asking != null) return
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            // Nothing to confirm with: the phone has no fingerprint or screen lock.
            saveLockEnabled(false)
            onDone("Fingerprint unlock is off. Lipin opens without asking.")
            return
        }
        onConfirmDone = onDone
        asking = Ask.TURN_OFF
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Turn off fingerprint unlock")
                .setSubtitle("Confirm it's you")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }

    private fun saveLockEnabled(enabled: Boolean) {
        AppSettings.setLockEnabled(this, enabled)
        lockEnabled = enabled
        hideFromRecents(enabled)
    }

    /** With the lock on, Android's Recents screen shows no picture of the last page. Screenshots still work on Android 13 and later. */
    private fun hideFromRecents(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!hide)
        } else if (hide) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun finishConfirm(message: String?) {
        val done = onConfirmDone
        onConfirmDone = null
        done?.invoke(message)
    }

    private fun authenticate() {
        if (asking == Ask.UNLOCK || unlocked) return
        val authenticators = authenticators
        when (BiometricManager.from(this).canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED,
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED -> {
                lockMessage = "This phone has no fingerprint or screen lock set up, so the app can't be " +
                    "locked. Add one in Settings → Security."
                canSkip = true
                return
            }
            else -> {
                lockMessage = "The fingerprint sensor isn't available right now. Try again in a moment."
                return
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock ${getString(R.string.app_name)}")
            .setSubtitle("Touch the fingerprint sensor")
            .setAllowedAuthenticators(authenticators)
            .build()
        finishConfirm(null) // the lock came back while you were turning it off, so opening comes first
        asking = Ask.UNLOCK
        prompt.authenticate(info)
    }

    private enum class Ask { UNLOCK, TURN_OFF }

    private companion object {
        const val RELOCK_AFTER_MS = 60_000L
    }
}

/** Whether the lock is open, for as long as the app keeps running. */
class LockState : ViewModel() {
    var unlocked = false
}
