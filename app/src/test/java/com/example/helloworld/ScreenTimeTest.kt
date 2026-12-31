package com.example.helloworld

import com.example.helloworld.UsageEvent.Kind.HIDDEN
import com.example.helloworld.UsageEvent.Kind.SCREEN_OFF
import com.example.helloworld.UsageEvent.Kind.SHOWN
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class ScreenTimeTest {
    @get:Rule
    val openYear = open2026()


    private fun shown(at: Long, app: String, screen: String = "Main") = UsageEvent(at, SHOWN, app, screen)
    private fun hidden(at: Long, app: String, screen: String = "Main") = UsageEvent(at, HIDDEN, app, screen)

    @Test
    fun addsUpEachVisit() {
        val events = listOf(shown(10, "chat"), hidden(25, "chat"), shown(30, "maps"), hidden(35, "maps"), shown(40, "chat"), hidden(50, "chat"))
        assertEquals(mapOf("chat" to 25L, "maps" to 5L), ScreenTime.onScreen(events, 0, 100))
    }

    @Test
    fun movingBetweenAnAppsOwnScreensCountsOnce() {
        val events = listOf(shown(10, "chat", "List"), shown(20, "chat", "Photo"), hidden(21, "chat", "List"), hidden(40, "chat", "Photo"))
        assertEquals(mapOf("chat" to 30L), ScreenTime.onScreen(events, 0, 100))
    }

    @Test
    fun aVisitAcrossMidnightIsSplitBetweenTheDays() {
        val events = listOf(shown(90, "video"), hidden(130, "video"))
        assertEquals(mapOf("video" to 10L), ScreenTime.onScreen(events, 0, 100))
        assertEquals(mapOf("video" to 30L), ScreenTime.onScreen(events, 100, 200))
    }

    @Test
    fun theScreenGoingOffEndsAVisitAndAnOpenAppCountsUntilNow() {
        val events = listOf(shown(10, "game"), UsageEvent(20, SCREEN_OFF), hidden(60, "game"), shown(70, "chat"))
        assertEquals(mapOf("game" to 10L, "chat" to 30L), ScreenTime.onScreen(events, 0, 100))
    }

    private fun december(vararg days: Int) = days.map { LocalDate.of(2026, 12, it) }

    @Test
    fun savesTheFinishedDaysThatAreNotInTheSheetYet() {
        val today = LocalDate.of(2026, 12, 29)
        val known = december(29, 21, 22, 27, 28).toSet()
        assertEquals(december(21, 22, 27, 28), ScreenTime.daysToSave(known, today, null))
        assertEquals(december(28), ScreenTime.daysToSave(known, today, LocalDate.of(2026, 12, 27)))
        assertEquals(emptyList<LocalDate>(), ScreenTime.daysToSave(known, today, LocalDate.of(2026, 12, 28)))
        // Over New Year the days go on: December's to the old year's tab, January's to the new one.
        val overNewYear = (0L..4L).map { LocalDate.of(2026, 12, 30).plusDays(it) }.toSet()
        at(LocalDateTime.of(2027, 1, 3, 10, 0)) {
            assertEquals(
                december(31) + listOf(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 2)),
                ScreenTime.daysToSave(overNewYear, LocalDate.of(2027, 1, 3), LocalDate.of(2026, 12, 30)),
            )
        }
    }

    private val names = mapOf("chat" to "WhatsApp", "game" to "Free Fire", "web" to "Chrome", "mail" to "Gmail")
    private val record = ScreenTimeRecord(
        mapOf(
            LocalDate.of(2026, 12, 21) to mapOf("chat" to 5280, "web" to 50),
            LocalDate.of(2026, 12, 23) to mapOf("game" to 2280, "chat" to 90, "web" to 50),
            LocalDate.of(2026, 12, 27) to mapOf("game" to 1800, "mail" to 59),
            LocalDate.of(2026, 12, 28) to mapOf("web" to 4620, "gone" to 60),
            LocalDate.of(2026, 12, 29) to emptyMap(),
        ),
        names,
    )

    @Test
    fun aWeekAddsUpEveryDayNotOnlyItsTopApps() {
        val state = ScreenTimeState.Ready(record, today = LocalDate.of(2026, 12, 29))
        // Chrome is under a minute on each day, but not over the week. Gmail stays under one.
        assertEquals(listOf(AppTime("WhatsApp", 89), AppTime("Free Fire", 68), AppTime("Chrome", 1)), state.topOfWeek(1))
        // An app that has no name any more goes by its package.
        assertEquals(listOf(AppTime("Chrome", 77), AppTime("gone", 1)), state.topOfWeek(0))
        assertEquals(1, state.earlierWeeks)
        assertEquals("21–27 Dec", formatRun(state.week(1)))
        assertEquals("28 Dec – 3 Jan", formatRun(state.week(0)))
    }

    @Test
    fun aDayIsUnknownOrEmptyOrHasItsApps() {
        val state = ScreenTimeState.Ready(record, today = LocalDate.of(2026, 12, 29))
        assertEquals(null, state.topOn(LocalDate.of(2026, 12, 20)))
        assertEquals(emptyList<AppTime>(), state.topOn(LocalDate.of(2026, 12, 29)))
        assertEquals(listOf(AppTime("Free Fire", 38), AppTime("WhatsApp", 1)), state.topOn(LocalDate.of(2026, 12, 23)))
        assertEquals(0, ScreenTimeState.Ready(ScreenTimeRecord(), LocalDate.of(2026, 12, 29)).earlierWeeks)
    }

    @Test
    fun aDayHasItsTopFive() {
        val day = LocalDate.of(2026, 12, 28)
        val busy = ScreenTimeRecord(mapOf(day to (1..7).associate { "app$it" to it * 60 }))
        assertEquals((7 downTo 3).map { AppTime("app$it", it) }, ScreenTimeState.Ready(busy, today = day).topOn(day))
    }

    @Test
    fun aWeekStartsOnMonday() {
        val week = DayRun(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27))
        assertEquals(week, ScreenTime.weekOf(LocalDate.of(2026, 12, 21)))
        assertEquals(week, ScreenTime.weekOf(LocalDate.of(2026, 12, 27)))
        assertEquals(7, week.dates.size)
    }

    @Test
    fun whatIsKeptOnThePhoneReadsBackTheSame() {
        assertEquals(record, ScreenTimeJson.decode(ScreenTimeJson.encode(record)))
    }

    @Test
    fun theNextRunIsFivePastMidnight() {
        assertEquals(Duration.ofMinutes(15), ScreenTimeWorker.untilAfterMidnight(LocalDateTime.of(2026, 12, 29, 23, 50)))
        assertEquals(Duration.ofMinutes(24 * 60 + 4), ScreenTimeWorker.untilAfterMidnight(LocalDateTime.of(2026, 12, 29, 0, 1)))
    }

    @Test
    fun theCellListsNamesAndTimes() {
        assertEquals("Chrome 1h 12m, Notes To Do 1h 05m, YouTube 9m", ScreenTime.cell(listOf(AppTime("Chrome", 72), AppTime("Notes, To Do", 65), AppTime("YouTube", 9))))
    }

    private val monday = LocalDate.of(2026, 12, 21)
    private val sent = mutableListOf<JSONObject>()

    /** A tab with the week from [monday], an orange row after it, and [filled] in column AE. */
    private fun repository(heading: String, filled: List<String>): RoutineRepository {
        fun serial(date: LocalDate) = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), date)
        val dates = JSONArray().put("Date")
        (0L..6L).forEach { dates.put(serial(monday.plusDays(it))) }
        dates.put("").put(serial(monday.plusDays(7)))
        val api = SheetsApi("token", "sheet") { method, _, _, body ->
            if (method == "POST") sent += body!!
            JSONObject().put(
                "valueRanges",
                JSONArray()
                    .put(JSONObject().put("values", JSONArray().put(dates)))
                    .put(JSONObject().put("values", JSONArray().put(JSONArray(listOf(heading) + filled)))),
            )
        }
        return RoutineRepository(api)
    }

    @Test
    fun fillsOnlyEmptyDaysThatHaveARow() {
        val repository = repository("Top Apps", listOf("", "Mine 5m"))
        val days = listOf(0L, 1L, 7L, 30L).associate { monday.plusDays(it) to "Chrome ${it}m" }
        runBlocking { repository.saveTopApps(days) }
        val data = sent.single().getJSONArray("data")
        assertEquals("RAW", sent.single().getString("valueInputOption"))
        assertEquals(
            mapOf("'DR 2026'!AE2" to "Chrome 0m", "'DR 2026'!AE10" to "Chrome 7m"),
            (0 until data.length()).associate { i ->
                data.getJSONObject(i).let { it.getString("range") to it.getJSONArray("values").getJSONArray(0).getString(0) }
            },
        )
    }

    @Test
    fun aLongerListReplacesOnlyTheSameShorterOne() {
        val three = "Chrome 9m, Maps 8m, Gmail 7m"
        val repository = repository("Top Apps", listOf(three, "Chrome 9m, Maps 8m, my note", "Chrome 9", "$three, YouTube 6m, Phone 5m"))
        runBlocking { repository.saveTopApps((0L..3L).associate { monday.plusDays(it) to "$three, YouTube 6m, Phone 5m" }) }
        val data = sent.single().getJSONArray("data")
        assertEquals(1, data.length())
        assertEquals("'DR 2026'!AE2", data.getJSONObject(0).getString("range"))
        assertEquals("$three, YouTube 6m, Phone 5m", data.getJSONObject(0).getJSONArray("values").getJSONArray(0).getString(0))
    }

    @Test
    fun neverWritesUnderAnotherHeading() {
        val repository = repository("Weight", emptyList())
        val error = assertThrows(SheetLayoutException::class.java) { runBlocking { repository.saveTopApps(mapOf(monday to "Chrome 5m")) } }
        assertTrue(error.message!!.contains("\"Weight\""))
        assertTrue(sent.isEmpty())
    }
}
