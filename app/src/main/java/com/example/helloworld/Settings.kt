package com.example.helloworld

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.launch

/** Settings kept on this phone. */
object AppSettings {
    private const val FILE = "lipin_settings"
    private const val FINGERPRINT_UNLOCK = "fingerprint_unlock"
    private const val SIGNED_IN = "signed_in"
    private const val NO_WORK_LEFT = "no_work_left_until"

    /** On unless you've turned it off in Settings. */
    fun isLockEnabled(context: Context): Boolean = prefs(context).getBoolean(FINGERPRINT_UNLOCK, true)

    fun setLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(FINGERPRINT_UNLOCK, enabled).apply()
    }

    /** Whether the last start got into your sheet, so the next one can open the day without waiting. */
    fun wasSignedIn(context: Context): Boolean = prefs(context).getBoolean(SIGNED_IN, false)

    fun setSignedIn(context: Context, signedIn: Boolean) {
        if (wasSignedIn(context) != signedIn) prefs(context).edit().putBoolean(SIGNED_IN, signedIn).apply()
    }

    /** The last day (as an epoch day) whose "No work" remarks you chose to leave under another task. */
    fun noWorkLeftUntil(context: Context): Long = prefs(context).getLong(NO_WORK_LEFT, Long.MIN_VALUE)

    fun setNoWorkLeftUntil(context: Context, epochDay: Long) {
        prefs(context).edit().putLong(NO_WORK_LEFT, epochDay).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

/** Lets the Settings screen turn the fingerprint lock on and off. [MainActivity] provides it. */
interface AppLockSettings {
    /** Whether Lipin asks for your fingerprint when it opens. */
    val enabled: Boolean

    /**
     * Turns the lock on, or off once you've confirmed with your fingerprint (or phone PIN).
     * [onDone] gets a message to show, or null when you cancelled.
     */
    fun change(enabled: Boolean, onDone: (String?) -> Unit)
}

val LocalAppLock = staticCompositionLocalOf<AppLockSettings?> { null }

/** Opens Settings from any page's header. Provided by the signed-in app. */
val LocalOpenSettings = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The ⚙️ in every page's header: opens Settings. */
@Composable
fun SettingsButton() {
    val open = LocalOpenSettings.current ?: return
    HeaderButton(Icons.Default.Settings, "Settings", open)
}

/** Full-screen settings, opened from the ⚙️ on any page's header. */
@Composable
fun SettingsScreen(snackbar: SnackbarHostState, onClose: () -> Unit) {
    val lock = LocalAppLock.current
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf(false) }

    PageFrame(
        header = {
            PageHeader(title = "Settings", leading = { HeaderButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClose) })
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_SIDE, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Security",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            if (lock != null) {
                SwitchRow(
                    emoji = "🔒",
                    title = "Fingerprint unlock",
                    subtitle = if (lock.enabled) {
                        "Lipin asks for your fingerprint (or phone PIN) when it opens, and after a minute away."
                    } else {
                        "Lipin opens without asking. Turn this on to lock it again."
                    },
                    checked = lock.enabled,
                    enabled = !changing,
                    onCheckedChange = { turnOn ->
                        changing = true
                        lock.change(turnOn) { message ->
                            changing = false
                            if (message != null) scope.launch { snackbar.showSnackbar(message) }
                        }
                    },
                )
            }
            // TMDB asks every app that uses it to say this.
            Note(
                "Movie posters and search come from TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB.",
                Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }
}
