package com.example.helloworld

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the home-screen widget shows: the day, the eight times, which one is saving, and a short
 * message. Kept in the widget's own storage; the app and the background saver both update it.
 */
object WidgetState {
    /** The buttons in the order of your day, two per row. */
    val FIELDS = listOf(
        RoutineField.WAKE_UP, RoutineField.OFFICE_IN,
        RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO,
        RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO,
        RoutineField.OFFICE_OUT, RoutineField.SLEEP,
    )

    val DATE = stringPreferencesKey("date")
    val MESSAGE = stringPreferencesKey("message")
    val REFRESHING = booleanPreferencesKey("refreshing")
    fun timeKey(field: RoutineField) = stringPreferencesKey("time_${field.name}")
    fun savingKey(field: RoutineField) = booleanPreferencesKey("saving_${field.name}")

    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    fun format(time: LocalTime): String = time.format(TIME)

    /** True if [prefs] belong to [date]; otherwise the stored times are from another day. */
    fun isFor(prefs: Preferences, date: LocalDate): Boolean = prefs[DATE] == date.toString()

    /** A button was tapped: show "Saving…" on it. */
    suspend fun markSaving(context: Context, date: LocalDate, field: RoutineField) = edit(context) { prefs ->
        moveTo(prefs, date)
        prefs[savingKey(field)] = true
        prefs.remove(MESSAGE)
    }

    /** The refresh button was tapped: show "…" on it. */
    suspend fun markRefreshing(context: Context, date: LocalDate) = edit(context) { prefs ->
        moveTo(prefs, date)
        prefs[REFRESHING] = true
        prefs.remove(MESSAGE)
    }

    /**
     * The background work finished, for a tap on [field] or a refresh (when [field] is null): show
     * the sheet's times (when known) and an optional message.
     */
    suspend fun finish(
        context: Context,
        date: LocalDate,
        field: RoutineField?,
        times: Map<RoutineField, LocalTime?>?,
        message: String?,
    ) = edit(context) { prefs ->
        moveTo(prefs, date)
        if (field != null) prefs[savingKey(field)] = false else prefs[REFRESHING] = false
        times?.let { put(prefs, it) }
        if (message != null) prefs[MESSAGE] = message else prefs.remove(MESSAGE)
    }

    /** The app loaded or saved today's row: show the same times on the widget. */
    suspend fun showDay(context: Context, date: LocalDate, times: Map<RoutineField, LocalTime?>) = edit(context) { prefs ->
        moveTo(prefs, date)
        put(prefs, times)
    }

    suspend fun showMessage(context: Context, message: String) = edit(context) { prefs -> prefs[MESSAGE] = message }

    /** A new day clears yesterday's times. */
    private fun moveTo(prefs: MutablePreferences, date: LocalDate) {
        if (prefs[DATE] != date.toString()) {
            FIELDS.forEach { prefs.remove(timeKey(it)); prefs.remove(savingKey(it)) }
            prefs.remove(MESSAGE)
            prefs.remove(REFRESHING)
            prefs[DATE] = date.toString()
        }
    }

    private fun put(prefs: MutablePreferences, times: Map<RoutineField, LocalTime?>) {
        FIELDS.forEach { field ->
            val time = times[field]
            if (time != null) prefs[timeKey(field)] = format(time) else prefs.remove(timeKey(field))
        }
    }

    /** Applies [change] to every Lipin widget on the home screen and redraws them. */
    private suspend fun edit(context: Context, change: (MutablePreferences) -> Unit) {
        val ids = GlanceAppWidgetManager(context).getGlanceIds(LipinWidget::class.java)
        for (id in ids) {
            updateAppWidgetState(context, id) { prefs -> change(prefs) }
            LipinWidget().update(context, id)
        }
    }
}
