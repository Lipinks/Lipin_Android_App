package com.example.helloworld

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Settings kept on this phone. */
object AppSettings {
    private const val FILE = "lipin_settings"
    private const val FINGERPRINT_UNLOCK = "fingerprint_unlock"

    /** On unless you've turned it off in Settings. */
    fun isLockEnabled(context: Context): Boolean = prefs(context).getBoolean(FINGERPRINT_UNLOCK, true)

    fun setLockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(FINGERPRINT_UNLOCK, enabled).apply()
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

/** The ⚙️ for the coloured headers: opens Settings. */
@Composable
fun SettingsButton() {
    val open = LocalOpenSettings.current ?: return
    IconButton(onClick = open) {
        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
    }
}

/** Full-screen settings, opened from the ⚙️ on any page's header. */
@Composable
fun SettingsScreen(onClose: () -> Unit) {
    val lock = LocalAppLock.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(HeaderGradient))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Security",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp),
            )
            if (lock != null) {
                Surface(
                    checked = lock.enabled,
                    onCheckedChange = { turnOn ->
                        changing = true
                        lock.change(turnOn) { message ->
                            changing = false
                            if (message != null) scope.launch { snackbar.showSnackbar(message) }
                        }
                    },
                    enabled = !changing,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("🔒", fontSize = 22.sp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Fingerprint unlock", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (lock.enabled) {
                                    "Lipin asks for your fingerprint (or phone PIN) when it opens, and after a minute away."
                                } else {
                                    "Lipin opens without asking. Turn this on to lock it again."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = lock.enabled, onCheckedChange = null, enabled = !changing)
                    }
                }
            }
        }
    }
}
