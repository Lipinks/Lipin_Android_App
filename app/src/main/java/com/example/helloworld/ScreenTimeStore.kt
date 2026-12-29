package com.example.helloworld

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Every app's time on screen for each finished day, kept on this phone. Android forgets its usage
 * log after about 10 days, and the sheet only has each day's top few, so a week's real totals come
 * from here.
 */
class ScreenTimeStore(private val context: Context) {
    private val file = File(context.filesDir, "screen_time.json")

    /**
     * Keeps the finished days that aren't kept yet, as far back as Android's log has all of a day,
     * and returns everything with today so far. Reads files and the log, so not for the main thread.
     */
    fun catchUp(): ScreenTimeRecord = synchronized(LOCK) {
        val log = UsageLog(context)
        val today = LocalDate.now()
        val kept = read()
        val last = kept.days.keys.maxOrNull()
        // From the day before the first one needed, so an app that was open at midnight counts.
        val oldest = today.minusDays(LOG_DAYS)
        val events = log.events((last ?: oldest).coerceIn(oldest, today.minusDays(1)))
        val next = when {
            last == null || last.isBefore(today.minusDays(SURE_DAYS)) -> log.firstWholeDay(events) ?: today
            else -> last.plusDays(1)
        }
        val finished = generateSequence(next) { it.plusDays(1) }.takeWhile { it.isBefore(today) }
            .associateWith { log.timePerApp(events, it) }
        val all = kept + named(finished, log)
        if (finished.isNotEmpty()) write(all)
        all + named(mapOf(today to log.timePerApp(events, today)), log)
    }

    private fun named(days: Map<LocalDate, Map<String, Int>>, log: UsageLog) =
        ScreenTimeRecord(days, days.values.flatMap { it.keys }.distinct().associateWith(log::name))

    private fun read(): ScreenTimeRecord {
        if (!file.exists()) return ScreenTimeRecord()
        return try {
            ScreenTimeJson.decode(file.readText())
        } catch (e: Exception) {
            // Put aside rather than written over: older days are nowhere else.
            file.renameTo(File(file.path + ".unreadable"))
            ScreenTimeRecord()
        }
    }

    private fun write(record: ScreenTimeRecord) {
        val temp = File(file.path + ".tmp")
        temp.writeText(ScreenTimeJson.encode(record))
        temp.renameTo(file)
    }

    private companion object {
        /** How far back Android's log can go. */
        const val LOG_DAYS = 10L

        /** A day this recent is surely still in the log from its start. */
        const val SURE_DAYS = 8L

        /** The nightly job and the open app can both catch up at the same moment. */
        val LOCK = Any()
    }
}

object ScreenTimeJson {
    fun encode(record: ScreenTimeRecord): String = JSONObject()
        .put("days", JSONObject().apply { record.days.toSortedMap().forEach { (date, apps) -> put(date.toString(), JSONObject(apps)) } })
        .put("names", JSONObject(record.names))
        .toString()

    fun decode(text: String): ScreenTimeRecord {
        val json = JSONObject(text)
        fun <T> JSONObject.toMap(value: JSONObject.(String) -> T): Map<String, T> = keys().asSequence().associateWith { value(it) }
        return ScreenTimeRecord(
            days = json.getJSONObject("days").toMap { day -> getJSONObject(day).toMap { getInt(it) } }.mapKeys { LocalDate.parse(it.key) },
            names = json.getJSONObject("names").toMap { getString(it) },
        )
    }
}
