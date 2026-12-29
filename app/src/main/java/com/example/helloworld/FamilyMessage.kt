package com.example.helloworld

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import java.time.LocalDate
import java.time.LocalTime

/** The Arattai app. */
const val ARATTAI_APP = "com.aratai.chat"

/** The message to your family group when you reach the office. You pick the group and send it in Arattai yourself. */
object FamilyMessage {
    /** Stands for the time in the message you write in Others. */
    const val TIME = "{time}"
    const val DEFAULT = "Reached office, $TIME 👍"
    const val NOT_INSTALLED = "Arattai isn't installed on this phone."

    fun text(template: String, time: LocalTime): String = template.replace(TIME, WidgetState.format(time), ignoreCase = true).trim()

    /** Office in was just filled in for the first time, and for today: not corrected, and not an older day. */
    fun isNews(date: LocalDate, today: LocalDate, before: LocalTime?, after: LocalTime?): Boolean =
        date == today && before == null && after != null
}

/** Opens Arattai's list of chats with [text] ready to send. False if Arattai isn't there. */
fun openArattai(context: Context, text: String): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            .setPackage(ARATTAI_APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    true
} catch (e: ActivityNotFoundException) {
    false
}

/** To the right of today's Office in, once it's filled. */
@Composable
fun TellFamilyButton(onClick: () -> Unit, modifier: Modifier = Modifier) = OfficeTile(TELL_FAMILY, onClick, modifier) {
    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
}

/** To the right of today's Office in until it's filled, and of Office out once it is: on your way there, and back. */
@Composable
fun ShareLocationButton(onClick: () -> Unit, modifier: Modifier = Modifier) = OfficeTile(SHARE_LOCATION, onClick, modifier) {
    // The same size as the other tile's icon, whatever the phone's text size is.
    val size = with(LocalDensity.current) { 15.dp.toSp() }
    Text("📍", fontSize = size, lineHeight = size, modifier = Modifier.clearAndSetSemantics {})
}

private const val TELL_FAMILY = "Tell family"
private const val SHARE_LOCATION = "Share location"

/** A tile as tall as the field it stands beside. Both have the same width, so nothing moves when one takes the other's place. */
@Composable
private fun OfficeTile(label: String, onClick: () -> Unit, modifier: Modifier, icon: @Composable () -> Unit) {
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val widest = remember(measurer, style) { listOf(TELL_FAMILY, SHARE_LOCATION).maxOf { measurer.measure(it, style, maxLines = 1).size.width } }
    FilledTonalButton(
        onClick = onClick,
        shape = TILE_SHAPE,
        contentPadding = PaddingValues(horizontal = 10.dp),
        modifier = modifier.heightIn(min = FIELD_HEIGHT),
    ) {
        Column(
            modifier = Modifier.width(with(LocalDensity.current) { widest.toDp() } + 1.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { icon() }
            Text(label, style = style, maxLines = 1)
        }
    }
}

/** Asked once Office in is saved in the app. */
@Composable
fun TellFamilyDialog(time: LocalTime, message: String, onTell: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🏢 Office in saved: ${WidgetState.format(time)}", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tell your family group you've reached?", style = MaterialTheme.typography.bodyLarge)
                Surface(Modifier.fillMaxWidth(), shape = TILE_SHAPE, color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface) {
                    Text(message, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
                }
            }
        },
        confirmButton = { Button(onClick = onTell) { Text("Tell family") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

/** The same question as a notification, for Office in saved from the widget. */
object FamilyNotification {
    private const val CHANNEL = "tell_family"
    private const val ID = 4102
    private const val TIME = "time"

    /** After this the news is old, so the notification goes away by itself. */
    private const val GONE_AFTER_MS = 2 * 60 * 60 * 1000L

    fun show(context: Context, time: LocalTime) {
        val message = AppSettings.familyMessage(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (message.isBlank() || !manager.areNotificationsEnabled()) return
        // High, so it drops down right where you just tapped the widget.
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Tell family", NotificationManager.IMPORTANCE_HIGH))
        val tell = PendingIntent.getActivity(
            context,
            0,
            Intent(context, TellFamilyActivity::class.java).putExtra(TIME, time.toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_heart)
                .setContentTitle("Office in saved: ${WidgetState.format(time)}")
                .setContentText("Tell your family group you've reached?")
                .setContentIntent(tell)
                .addAction(0, "Tell family", tell)
                .setAutoCancel(true)
                .setTimeoutAfter(GONE_AFTER_MS)
                .build(),
        )
    }

    /** The notification was tapped: takes it away and opens Arattai. */
    fun open(activity: Activity, intent: Intent) {
        activity.getSystemService(NotificationManager::class.java).cancel(ID)
        val time = intent.getStringExtra(TIME)?.let(LocalTime::parse) ?: return
        if (!openArattai(activity, FamilyMessage.text(AppSettings.familyMessage(activity), time))) {
            Toast.makeText(activity, FamilyMessage.NOT_INSTALLED, Toast.LENGTH_LONG).show()
        }
    }
}

/** Shows nothing itself: a notification's button can't both open Arattai and take the notification away. */
class TellFamilyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FamilyNotification.open(this, intent)
        finish()
    }
}
