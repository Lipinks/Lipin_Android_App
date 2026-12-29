package com.example.helloworld

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

/** Which calendar the LNS events go to, and what they look like. */
object CalendarConfig {
    /** A calendar under "My calendars" in Google Calendar. */
    const val CALENDAR_NAME = "Hollywood movie day"

    /** The event title. */
    const val EVENT_TITLE = "⏳"

    /**
     * A hidden tag on each event the app creates, holding its date, so it can find it again. It keeps
     * its first name, from when these were "happy days": the events already there carry it.
     */
    const val DATE_PROPERTY = "lipinHappyDay"
}

/** The Google Calendar API answered with an error. */
class CalendarApiException(val httpCode: Int, message: String) : Exception(message)

class CalendarNotFoundException : Exception(
    "There's no calendar called \"${CalendarConfig.CALENDAR_NAME}\" under My calendars. " +
        "Check its name in Google Calendar, or change CalendarConfig.CALENDAR_NAME."
)

/** What saving a day did in the calendar. */
enum class CalendarChange { ADDED, ALREADY_THERE, REMOVED, NOTHING_TO_REMOVE }

/** The few Google Calendar API (v3) calls the app needs. */
class CalendarApi(private val accessToken: String) {
    private val base = "https://www.googleapis.com/calendar/v3"

    /** Calendars you own (one page of them). */
    suspend fun calendarList(pageToken: String?): JSONObject = googleRequest(
        "GET", "$base/users/me/calendarList", accessToken,
        listOf("minAccessRole" to "owner", "maxResults" to "250") + listOfNotNull(pageToken?.let { "pageToken" to it }),
        error = ::CalendarApiException,
    )

    /** Events in [calendarId] carrying the hidden tag [property] (for example "lipinHappyDay=2026-11-10"). */
    suspend fun eventsTagged(calendarId: String, property: String): JSONObject = googleRequest(
        "GET", "$base/calendars/${Uri.encode(calendarId)}/events", accessToken,
        listOf("privateExtendedProperty" to property, "showDeleted" to "false", "maxResults" to "50"),
        error = ::CalendarApiException,
    )

    suspend fun insertEvent(calendarId: String, event: JSONObject): JSONObject = googleRequest(
        "POST", "$base/calendars/${Uri.encode(calendarId)}/events", accessToken,
        body = event,
        error = ::CalendarApiException,
    )

    suspend fun deleteEvent(calendarId: String, eventId: String) {
        googleRequest(
            "DELETE", "$base/calendars/${Uri.encode(calendarId)}/events/${Uri.encode(eventId)}", accessToken,
            error = ::CalendarApiException,
        )
    }
}

/**
 * Keeps the Hollywood movie day calendar in step with the LNS column: one all-day ⏳ event on each
 * LNS day you save, and none on days you untick. Only touches events the app created.
 */
class LnsCalendar(private val api: CalendarApi) {

    suspend fun sync(date: LocalDate, lns: Boolean): CalendarChange {
        val calendarId = findCalendar()
        val existing = api.eventsTagged(calendarId, "${CalendarConfig.DATE_PROPERTY}=$date").eventIds()
        return if (lns) {
            if (existing.isNotEmpty()) {
                CalendarChange.ALREADY_THERE
            } else {
                api.insertEvent(calendarId, lnsEventBody(date))
                CalendarChange.ADDED
            }
        } else {
            existing.forEach { api.deleteEvent(calendarId, it) }
            if (existing.isEmpty()) CalendarChange.NOTHING_TO_REMOVE else CalendarChange.REMOVED
        }
    }

    private suspend fun findCalendar(): String {
        var page: String? = null
        do {
            val reply = api.calendarList(page)
            findCalendarId(reply, CalendarConfig.CALENDAR_NAME)?.let { return it }
            page = reply.optString("nextPageToken").ifBlank { null }
        } while (page != null)
        throw CalendarNotFoundException()
    }

    private fun JSONObject.eventIds(): List<String> {
        val items = optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            items.optJSONObject(i)?.takeIf { it.optString("status") != "cancelled" }?.optString("id")?.takeIf { it.isNotBlank() }
        }
    }
}

/** The calendar called [name] in a calendarList reply (your own renamed title wins), or null. */
internal fun findCalendarId(reply: JSONObject, name: String): String? {
    val items = reply.optJSONArray("items") ?: return null
    for (i in 0 until items.length()) {
        val calendar = items.optJSONObject(i) ?: continue
        val title = calendar.optString("summaryOverride").ifBlank { calendar.optString("summary") }
        if (title.trim().equals(name.trim(), ignoreCase = true)) return calendar.optString("id").ifBlank { null }
    }
    return null
}

/** An all-day ⏳ event on [date] that doesn't repeat, shows you as free, and has no reminders. */
internal fun lnsEventBody(date: LocalDate): JSONObject = JSONObject()
    .put("summary", CalendarConfig.EVENT_TITLE)
    .put("start", JSONObject().put("date", date.toString()))
    .put("end", JSONObject().put("date", date.plusDays(1).toString())) // all-day: the end date is exclusive
    .put("transparency", "transparent")
    .put("reminders", JSONObject().put("useDefault", false).put("overrides", JSONArray()))
    .put("extendedProperties", JSONObject().put("private", JSONObject().put(CalendarConfig.DATE_PROPERTY, date.toString())))

/** A short reason the calendar step didn't work, saying what to check. */
fun calendarProblem(e: Exception): String {
    val message = e.message.orEmpty()
    return when {
        e is CalendarNotFoundException -> message
        e is CalendarApiException && e.httpCode == 403 && ("has not been used" in message || "is disabled" in message) ->
            "Turn on the Google Calendar API in Google Cloud (APIs & Services → Library)."
        e is CalendarApiException && e.httpCode == 403 ->
            "The app isn't allowed to use your calendar. Save the day again and allow calendar access. ($message)"
        e is CalendarApiException && e.httpCode == 401 -> "Google's calendar sign-in expired. Save the day again."
        e is CalendarApiException -> "Google Calendar error ${e.httpCode}: $message"
        e is IOException -> "No internet connection."
        else -> message.ifBlank { e.javaClass.simpleName }
    }
}
