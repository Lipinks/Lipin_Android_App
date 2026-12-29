package com.example.helloworld

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How long an app was on screen in a day or a week. */
data class AppTime(val name: String, val minutes: Int)

/** Something in Android's usage log. [app] is a package name, and [screen] one of its screens. */
data class UsageEvent(val at: Long, val kind: Kind, val app: String = "", val screen: String = "") {
    enum class Kind { SHOWN, HIDDEN, SCREEN_OFF }
}

/**
 * Every app's time on screen, day by day, in seconds by package name. The latest day may still be
 * running. [names] are the apps' names as the home screen shows them.
 */
data class ScreenTimeRecord(
    val days: Map<LocalDate, Map<String, Int>> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
) {
    /** The [count] apps used most over [dates] together, longest first. Less than a minute doesn't count. */
    fun top(dates: Collection<LocalDate>, count: Int): List<AppTime> {
        val total = mutableMapOf<String, Int>()
        for (date in dates) days[date]?.forEach { (app, seconds) -> total.merge(app, seconds, Int::plus) }
        return total.entries.filter { it.value >= 60 }.sortedByDescending { it.value }.take(count)
            .map { (app, seconds) -> AppTime(names[app] ?: app, seconds / 60) }
    }

    operator fun plus(other: ScreenTimeRecord) = ScreenTimeRecord(days + other.days, names + other.names)
}

/** What the "Top apps" cards show. */
sealed interface ScreenTimeState {
    /** Android doesn't let Lipin read the usage log yet. */
    data object NotAllowed : ScreenTimeState

    /** [savedUntil] is the last day that's in the sheet, and [problem] why a later one isn't. */
    data class Ready(
        val record: ScreenTimeRecord,
        val today: LocalDate,
        val savedUntil: LocalDate? = null,
        val problem: String? = null,
    ) : ScreenTimeState {
        /** [date]'s top apps, or null for a day Lipin knows nothing about. */
        fun topOn(date: LocalDate): List<AppTime>? = if (date in record.days) record.top(listOf(date), ScreenTime.TOP) else null

        /** How many weeks before this one there's something to show. */
        val earlierWeeks: Int
            get() {
                val first = record.days.keys.minOrNull() ?: return 0
                return ChronoUnit.WEEKS.between(ScreenTime.weekOf(first).start, ScreenTime.weekOf(today).start).toInt().coerceAtLeast(0)
            }

        /** The week [weeksBack] weeks before this one. */
        fun week(weeksBack: Int): DayRun = ScreenTime.weekOf(today.minusWeeks(weeksBack.toLong()))

        fun topOfWeek(weeksBack: Int): List<AppTime> = record.top(week(weeksBack).dates, ScreenTime.TOP_OF_WEEK)
    }
}

/** Adds up the time each app was on screen, a calendar day (midnight to midnight) at a time. */
object ScreenTime {
    /** The column of DR 2026 that holds each day's top apps. Only [ScreenTimeWorker] writes there. */
    const val COLUMN = "AE"
    const val HEADER = "Top Apps"

    /** How many apps make a day's list, in the app and in the sheet. */
    const val TOP = 3

    /** A week has more variety, so its list is longer. */
    const val TOP_OF_WEEK = 5

    /**
     * The milliseconds each app was on screen between [from] and [to]. [events] are in time order
     * and should start a while before [from], so an app that was already open is counted too.
     */
    fun onScreen(events: List<UsageEvent>, from: Long, to: Long): Map<String, Long> {
        val total = mutableMapOf<String, Long>()
        val screens = mutableMapOf<String, MutableSet<String>>()
        val since = mutableMapOf<String, Long>()
        fun close(app: String, at: Long) {
            screens.remove(app)
            val start = maxOf(since.remove(app) ?: return, from)
            val end = minOf(at, to)
            if (end > start) total.merge(app, end - start, Long::plus)
        }
        for (event in events) when (event.kind) {
            UsageEvent.Kind.SHOWN -> {
                screens.getOrPut(event.app) { mutableSetOf() } += event.screen
                since.putIfAbsent(event.app, event.at)
            }
            // Moving between an app's own screens can show the next one before hiding the last.
            UsageEvent.Kind.HIDDEN -> screens[event.app]?.let { open ->
                if (open.remove(event.screen) && open.isEmpty()) close(event.app, event.at)
            }
            UsageEvent.Kind.SCREEN_OFF -> since.keys.toList().forEach { close(it, event.at) }
        }
        since.keys.toList().forEach { close(it, to) }
        return total
    }

    /** The finished days in [known] that still have to go to the sheet: the 2026 ones after [savedUntil]. */
    fun daysToSave(known: Set<LocalDate>, today: LocalDate, savedUntil: LocalDate?): List<LocalDate> =
        known.filter { it.isBefore(today) && (savedUntil == null || it.isAfter(savedUntil)) && SheetConfig.isInRange(it) }.sorted()

    /** The week [date] is in, Monday to Sunday like in the sheet. */
    fun weekOf(date: LocalDate): DayRun {
        val monday = date.minusDays(date.dayOfWeek.value - 1L)
        return DayRun(monday, monday.plusDays(6))
    }

    /** "Chrome 1h 12m, YouTube 58m, WhatsApp 19m", as it's written in the sheet. */
    fun cell(apps: List<AppTime>): String = apps.joinToString(", ") { "${it.name.replace(",", "")} ${it.minutes.asDuration()}" }
}

/** Android's own usage log. Reading it needs "Usage access", which you turn on in the phone's settings. */
class UsageLog(private val context: Context) {
    private val zone = ZoneId.systemDefault()

    val allowed: Boolean
        get() {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }

    /** Everything since the start of [from] that says which app is on screen. */
    fun events(from: LocalDate): List<UsageEvent> {
        val manager = context.getSystemService(UsageStatsManager::class.java)
        val log = manager.queryEvents(startOf(from), System.currentTimeMillis()) ?: return emptyList()
        val events = mutableListOf<UsageEvent>()
        val event = UsageEvents.Event()
        while (log.getNextEvent(event)) {
            val kind = when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UsageEvent.Kind.SHOWN
                UsageEvents.Event.ACTIVITY_PAUSED -> UsageEvent.Kind.HIDDEN
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> UsageEvent.Kind.SCREEN_OFF
                else -> continue
            }
            events += UsageEvent(event.timeStamp, kind, event.packageName.orEmpty(), event.className.orEmpty())
        }
        return events
    }

    /** The first day the log has from its start: the one after the day of its first event. */
    fun firstWholeDay(events: List<UsageEvent>): LocalDate? =
        events.firstOrNull()?.let { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate().plusDays(1) }

    /** The seconds each app was on screen on [date]. The home screen and Android's own pop-ups don't count. */
    fun timePerApp(events: List<UsageEvent>, date: LocalDate): Map<String, Int> {
        val end = minOf(startOf(date.plusDays(1)), System.currentTimeMillis())
        return ScreenTime.onScreen(events, startOf(date), end)
            .filterKeys { it in apps && it != home }
            .mapValues { (_, time) -> (time / 1000).toInt() }
            .filterValues { it > 0 }
    }

    /** [app]'s name as the home screen shows it. */
    fun name(app: String): String = apps[app]?.loadLabel(context.packageManager)?.toString()?.trim().orEmpty().ifEmpty { app }

    /** Everything you can open from the home screen. */
    private val apps by lazy {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .associateBy { it.activityInfo.packageName }
    }

    private val home by lazy {
        context.packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }

    private fun startOf(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()
}
