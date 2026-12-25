package com.example.helloworld

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Covers the whole app until you unlock with your fingerprint (or your phone's PIN as a backup).
 * It swallows every touch, so nothing underneath can be used while it shows.
 */
@Composable
fun LockScreen(message: String?, canSkip: Boolean, onUnlock: () -> Unit, onSkip: () -> Unit) {
    HeroScreen(Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
        Box(
            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LipinIcons.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text(
            text = "${stringResource(R.string.app_name)} is locked",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Use your fingerprint to open the app.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(30.dp))
        HeroButton("Unlock", onUnlock)
        if (message != null) {
            Spacer(Modifier.height(18.dp))
            HeroNote(message)
        }
        if (canSkip) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onSkip) { Text("Open without a lock", color = Color.White) }
        }
    }
}
