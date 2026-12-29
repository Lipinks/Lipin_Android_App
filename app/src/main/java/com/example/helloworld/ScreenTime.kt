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

/** How long an app was on screen in one day. */
data class AppTime(val name: String, val minutes: Int)

/** Something in Android's usage log. [app] is a package name, and [screen] one of its screens. */
data class UsageEvent(val at: Long, val kind: Kind, val app: String = "", val screen: String = "") {
    enum class Kind { SHOWN, HIDDEN, SCREEN_OFF }
}

/** What the "Top apps today" card shows. */
sealed interface ScreenTimeState {
    /** Android doesn't let Lipin read the usage log yet. */
    data object NotAllowed : ScreenTimeState

    /** [savedUntil] is the last day that's in the sheet, and [problem] why a later one isn't. */
    data class Ready(val apps: List<AppTime>, val savedUntil: LocalDate? = null, val problem: String? = null) : ScreenTimeState
}

/** Adds up the time each app was on screen, a calendar day (midnight to midnight) at a time. */
object ScreenTime {
    /** The column of DR 2026 that holds each day's top apps. Only [ScreenTimeWorker] writes there. */
    const val COLUMN = "AE"
    const val HEADER = "Top Apps"

    /** How many apps make the list. */
    const val TOP = 3

    /** Android keeps its usage log for about this many days. */
    const val LOG_DAYS = 10L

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

    /**
     * The finished days that still have to go to the sheet: after [savedUntil], and not before
     * [firstWholeDay], since the log no longer has all of an earlier day.
     */
    fun daysToSave(today: LocalDate, savedUntil: LocalDate?, firstWholeDay: LocalDate): List<LocalDate> {
        val start = maxOf(firstWholeDay, savedUntil?.plusDays(1) ?: firstWholeDay)
        return generateSequence(start) { it.plusDays(1) }
            .takeWhile { it.isBefore(today) }
            .filter { SheetConfig.isInRange(it) }
            .toList()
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

    /** [date]'s most used apps, longest first. The home screen and Android's own pop-ups don't count. */
    fun topApps(events: List<UsageEvent>, date: LocalDate): List<AppTime> {
        val packages = context.packageManager
        val apps = packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .associateBy { it.activityInfo.packageName }
        val home = packages.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
        val end = minOf(startOf(date.plusDays(1)), System.currentTimeMillis())
        return ScreenTime.onScreen(events, startOf(date), end)
            .filter { (app, time) -> app in apps && app != home && time >= MINUTE }
            .entries.sortedByDescending { it.value }
            .take(ScreenTime.TOP)
            .map { (app, time) -> AppTime(apps.getValue(app).loadLabel(packages).toString().trim(), (time / MINUTE).toInt()) }
    }

    private fun startOf(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    private companion object {
        const val MINUTE = 60_000L
    }
}
