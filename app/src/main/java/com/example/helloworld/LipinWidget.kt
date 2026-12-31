package com.example.helloworld

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Registers the widget with Android. */
class LipinWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LipinWidget()
}

/**
 * "Lipin · Today": eight buttons (wake up, office in, lunch and snacks from/to, office out,
 * sleep) that save the current time to today's row in the year's DR tab without opening the app, and a
 * "Days without ⏳" bar under them. Tapping the top line opens the app.
 */
class LipinWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { WidgetContent(currentState()) }
    }
}

/** Which button was tapped, passed from the widget to [LogTimeAction]. */
private val FIELD_PARAM = ActionParameters.Key<String>("field")

private val HEADER_DATE = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

// Light and dark-mode colours, matching the app.
private val BACKGROUND = ColorProvider(day = Color(0xFFF3F5F9), night = Color(0xFF111827))
private val TITLE = ColorProvider(day = Color(0xFF0F766E), night = Color(0xFF5EEAD4))
private val TEXT = ColorProvider(day = Color(0xFF111827), night = Color(0xFFE5E7EB))
private val MUTED = ColorProvider(day = Color(0xFF4B5563), night = Color(0xFF9CA3AF))
private val EMPTY_BUTTON = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF1F2937))
private val FILLED_BUTTON = ColorProvider(day = Color(0xFFCCF3EC), night = Color(0xFF134E4A))
private val BAR_TRACK = ColorProvider(day = Color(0xFFE5E7EB), night = Color(0xFF374151))
private val BAR_FILL = ColorProvider(day = Color(0xFFF97316), night = Color(0xFFFB923C))
private val BAR_RECORD = ColorProvider(day = Color(0xFFEAB308), night = Color(0xFFFACC15))

private fun emojiFor(field: RoutineField) = when (field) {
    RoutineField.WAKE_UP -> "⏰"
    RoutineField.OFFICE_IN -> "🏢"
    RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO -> "🍱"
    RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO -> "🍪"
    RoutineField.OFFICE_OUT -> "🏠"
    else -> "🌙"
}

@Composable
private fun WidgetContent(prefs: Preferences) {
    val today = SheetConfig.logicalDate()
    val current = WidgetState.isFor(prefs, today)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(BACKGROUND)
            .cornerRadius(24.dp)
            .padding(12.dp),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Title and date open the app.
            Row(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("❤️ Lipin", style = TextStyle(color = TITLE, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.defaultWeight())
                Text(today.format(HEADER_DATE), style = TextStyle(color = MUTED, fontSize = 13.sp))
            }
            Spacer(GlanceModifier.width(8.dp))
            // Refresh: read today's row from the sheet again.
            Box(
                modifier = GlanceModifier
                    .size(30.dp)
                    .cornerRadius(15.dp)
                    .background(EMPTY_BUTTON)
                    .clickable(actionRunCallback<RefreshAction>()),
                contentAlignment = Alignment.Center,
            ) {
                val refreshing = current && prefs[WidgetState.REFRESHING] == true
                Text(
                    text = if (refreshing) "…" else "↻",
                    style = TextStyle(color = TITLE, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                )
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        // Glance draws at most 10 items per column, so the buttons get a column of their own.
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            WidgetState.FIELDS.chunked(2).forEachIndexed { index, pair ->
                if (index > 0) Spacer(GlanceModifier.height(6.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    pair.forEachIndexed { i, field ->
                        if (i > 0) Spacer(GlanceModifier.width(8.dp))
                        TimeButton(
                            field = field,
                            time = if (current) prefs[WidgetState.timeKey(field)] else null,
                            saving = current && prefs[WidgetState.savingKey(field)] == true,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                    }
                }
            }
        }
        val message = if (current) prefs[WidgetState.MESSAGE] else null
        if (message != null) {
            Spacer(GlanceModifier.height(6.dp))
            Text(message, style = TextStyle(color = MUTED, fontSize = 11.sp), maxLines = 2)
        }
        // The bar sits at the bottom, in the space under the buttons.
        Spacer(GlanceModifier.height(8.dp))
        Spacer(GlanceModifier.defaultWeight())
        StreakBar(WidgetState.streak(prefs, today), today.year)
    }
}

/**
 * "Days without ⏳": the current run against the longest earlier run of the year, as a bar from
 * one to the other. 🏆 once the current run is the longest.
 */
@Composable
private fun StreakBar(streak: LnsStreak?, year: Int) {
    Column(modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Days without ⏳", style = TextStyle(color = MUTED, fontSize = 11.sp), maxLines = 1)
            Spacer(GlanceModifier.defaultWeight())
            val note = when {
                streak == null -> "Tap ↻ to load"
                streak.isRecord -> "🏆 new $year record"
                streak.isTie -> "= $year longest"
                streak.current == 0 -> "⏳ today"
                else -> null
            }
            if (note != null) Text(note, style = TextStyle(color = MUTED, fontSize = 11.sp), maxLines = 1)
        }
        if (streak != null) {
            Spacer(GlanceModifier.height(4.dp))
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (streak.isRecord) "🏆 ${streak.current}" else "${streak.current}",
                    style = TextStyle(color = TEXT, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(8.dp))
                LinearProgressIndicator(
                    progress = streak.progress,
                    modifier = GlanceModifier.defaultWeight().height(10.dp),
                    color = if (streak.isRecord) BAR_RECORD else BAR_FILL,
                    backgroundColor = BAR_TRACK,
                )
                // The right end is the longest run; after a record it shows the run that was beaten.
                val end = when {
                    !streak.isRecord -> "${streak.longest}"
                    streak.longest > 0 -> "was ${streak.longest}"
                    else -> null
                }
                if (end != null) {
                    Spacer(GlanceModifier.width(8.dp))
                    Text(end, style = TextStyle(color = MUTED, fontSize = 13.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TimeButton(field: RoutineField, time: String?, saving: Boolean, modifier: GlanceModifier) {
    Column(
        modifier = modifier
            .background(if (time != null) FILLED_BUTTON else EMPTY_BUTTON)
            .cornerRadius(14.dp)
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .clickable(actionRunCallback<LogTimeAction>(actionParametersOf(FIELD_PARAM to field.name))),
    ) {
        Text("${emojiFor(field)} ${field.label}", style = TextStyle(color = MUTED, fontSize = 11.sp), maxLines = 1)
        Text(
            text = when {
                saving -> "Saving…"
                time != null -> "$time ✓"
                else -> "Tap to log"
            },
            style = TextStyle(
                color = TEXT,
                fontSize = if (time != null && !saving) 15.sp else 13.sp,
                fontWeight = if (time != null && !saving) FontWeight.Bold else FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

/**
 * A button was tapped: note the time right away (the 4 AM rule decides the day), show
 * "Saving…", and hand the sheet work to [LogTimeWorker].
 */
class LogTimeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val field = parameters[FIELD_PARAM]?.let { name -> RoutineField.entries.firstOrNull { it.name == name } } ?: return
        val now = SheetConfig.clock()
        val date = SheetConfig.logicalDate(now)
        if (!SheetConfig.isInRange(date)) {
            WidgetState.showMessage(context, "Lipin's sheets start in ${SheetConfig.FIRST_YEAR}. Check your phone's date.")
            return
        }
        WidgetState.markSaving(context, date, field)
        LogTimeWorker.enqueue(context, field, date, now.toLocalTime().truncatedTo(ChronoUnit.MINUTES))
    }
}

/** The refresh button: re-read today's row from the sheet and show its times. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val date = SheetConfig.logicalDate()
        if (!SheetConfig.isInRange(date)) {
            WidgetState.showMessage(context, "Lipin's sheets start in ${SheetConfig.FIRST_YEAR}. Check your phone's date.")
            return
        }
        WidgetState.markRefreshing(context, date)
        LogTimeWorker.enqueueRefresh(context, date)
    }
}

/** Shown in the widget's message line when a time is already there. */
internal fun alreadyMessage(field: RoutineField, time: LocalTime): String =
    "${field.label} was already ${WidgetState.format(time)}. Open Lipin to change it."
