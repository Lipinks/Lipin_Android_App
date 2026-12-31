package com.example.helloworld

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** The room around the notice when it sits above a page's list. */
val LOCKED_BANNER_SPACE = Modifier.padding(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 8.dp)

/** Says at the top of a page that [year] is locked. */
@Composable
fun LockedBanner(year: Int, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = TILE_SHAPE,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔒")
            Spacer(Modifier.width(10.dp))
            Text(YearLock.notice(year), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * While [locked], lets what's inside scroll but not be tapped: for a day that can only be viewed.
 * [onTap] runs when something is tapped anyway, to say why nothing happens.
 */
fun Modifier.viewOnly(locked: Boolean, onTap: () -> Unit): Modifier = if (!locked) this else composed {
    val tapped by rememberUpdatedState(onTap)
    pointerInput(Unit) {
        awaitEachGesture {
            // Taking the press here, before the fields get it, keeps them from being tapped. A
            // drag still scrolls: scrolling doesn't need the press to be untaken.
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
            if (waitForUpOrCancellation(PointerEventPass.Initial) != null) tapped()
        }
    }
}
