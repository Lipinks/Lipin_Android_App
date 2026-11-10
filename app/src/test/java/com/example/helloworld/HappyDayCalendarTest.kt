package com.example.helloworld

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** The 😃 event the app sends, and how it finds the Hollywood movie day calendar. */
class HappyDayCalendarTest {

    @Test
    fun happyEventIsAnAllDayNonRepeatingSmileyWithNoReminders() {
        val event = happyEventBody(LocalDate.of(2026, 11, 10))

        assertEquals("😃", event.getString("summary"))
        assertEquals("2026-11-10", event.getJSONObject("start").getString("date"))
        assertEquals("2026-11-11", event.getJSONObject("end").getString("date")) // the day after: one whole day
        assertFalse(event.getJSONObject("start").has("dateTime")) // all-day, no time
        assertFalse(event.has("recurrence")) // "Doesn't repeat"
        assertFalse(event.getJSONObject("reminders").getBoolean("useDefault"))
        assertEquals(0, event.getJSONObject("reminders").getJSONArray("overrides").length())
        assertEquals("2026-11-10", event.getJSONObject("extendedProperties").getJSONObject("private").getString("lipinHappyDay"))
    }

    @Test
    fun calendarIsFoundByNameEvenIfRenamedOrDifferentlyCased() {
        val reply = JSONObject().put(
            "items",
            JSONArray()
                .put(JSONObject().put("id", "primary-id").put("summary", "lipin@example.com"))
                .put(JSONObject().put("id", "movie-id@group.calendar.google.com").put("summary", "hollywood movie day "))
                .put(JSONObject().put("id", "renamed-id").put("summary", "Old name").put("summaryOverride", "Birthdays")),
        )
        assertEquals("movie-id@group.calendar.google.com", findCalendarId(reply, "Hollywood movie day"))
        assertEquals("renamed-id", findCalendarId(reply, "Birthdays"))
        assertNull(findCalendarId(reply, "Holidays in India"))
    }
}
