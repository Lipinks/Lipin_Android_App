package com.example.helloworld

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Opens Others from any page's header. Provided by the signed-in app. */
val LocalOpenOthers = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The ☰ in every page's header: opens Others. */
@Composable
fun OthersButton() {
    val open = LocalOpenOthers.current ?: return
    HeaderButton(Icons.Default.Menu, "Others", open)
}

/** Everything that isn't in the bottom bar: Movies, and the app's settings. */
@Composable
fun OthersScreen(snackbar: SnackbarHostState, onOpenMovies: () -> Unit, onClose: () -> Unit) {
    val lock = LocalAppLock.current
    val scope = rememberCoroutineScope()
    var changing by remember { mutableStateOf(false) }

    PageFrame(
        header = {
            PageHeader(title = "Others", leading = { HeaderButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClose) })
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_SIDE, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LinkRow(LipinIcons.Movies, "Movies", "A calendar of the movies and shows you watched", onOpenMovies)
            if (lock != null) {
                Text(
                    text = "Security",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 10.dp),
                )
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

/** A row that opens a page: its icon, its name and what's there. */
@Composable
private fun LinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CARD_SHAPE,
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}
