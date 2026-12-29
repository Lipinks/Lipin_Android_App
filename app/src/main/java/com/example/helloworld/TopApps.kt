package com.example.helloworld

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** The most used apps of the day that's open in Daily entry. */
@Composable
fun DayTopApps(date: LocalDate, apps: List<AppTime>) {
    Section("📱", "Top apps", trailing = { Note(date.format(SHORT_DAY)) }) { AppBars(apps) }
}

/** The most used apps of a week, with arrows to the weeks before. Asks for "Usage access" until it's on. */
@Composable
fun WeekTopApps(state: ScreenTimeState, weeksBack: Int, onShowWeek: (Int) -> Unit) {
    when (state) {
        ScreenTimeState.NotAllowed -> Section("📱", "Top apps") {
            val context = LocalContext.current
            Text(
                text = "To show your screen time, Lipin needs “Usage access”. Tap Allow and turn it on for Lipin.",
                style = MaterialTheme.typography.bodyMedium,
            )
            FilledTonalButton(onClick = { openUsageAccess(context) }) { Text("Allow") }
        }
        is ScreenTimeState.Ready -> {
            val back = weeksBack.coerceIn(0, state.earlierWeeks)
            Section(
                emoji = "📱",
                title = "Top apps",
                trailing = {
                    // Moved out by the space around the arrow, so it lines up with the times below.
                    Row(Modifier.offset(x = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Arrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous week", back < state.earlierWeeks) { onShowWeek(back + 1) }
                        Text(if (back == 0) "This week" else formatRun(state.week(back)), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Arrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next week", back > 0) { onShowWeek(back - 1) }
                    }
                },
            ) {
                AppBars(state.topOfWeek(back))
                Note(
                    when {
                        state.problem != null -> "Not saved to your sheet: ${state.problem}"
                        state.savedUntil != null -> "Daily top ${ScreenTime.TOP} saved to your sheet up to ${state.savedUntil.format(SHORT_DAY)}"
                        else -> "Each day's top ${ScreenTime.TOP} goes to your sheet after midnight"
                    }
                )
            }
        }
    }
}

/** Narrower than a header's button, to leave room for the title with large text. */
@Composable
private fun Arrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(36.dp), enabled) { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) }
}

/** One row for each app, with its bar against the longest. */
@Composable
private fun AppBars(apps: List<AppTime>) {
    if (apps.isEmpty()) Text("No app was open for a minute or more.", style = MaterialTheme.typography.bodyMedium)
    apps.forEach { app ->
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Text(app.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.34f))
            Spacer(Modifier.width(10.dp))
            ShareLine(app.minutes.toFloat() / apps.first().minutes, MaterialTheme.colorScheme.primary, Modifier.weight(0.42f), height = 10.dp)
            Text(app.minutes.asDuration(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(0.24f))
        }
    }
}

/** Opens the phone's "Usage access" page: Lipin's own where the phone has one, otherwise the list of apps. */
private fun openUsageAccess(context: Context) {
    val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    val own = Intent(list).setData(Uri.fromParts("package", context.packageName, null))
    for (page in listOf(own, list)) {
        try {
            context.startActivity(page)
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next one.
        }
    }
}
