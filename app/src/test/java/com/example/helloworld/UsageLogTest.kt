package com.example.helloworld

import android.app.AppOpsManager
import android.app.Application
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Reading Android's usage log, on a phone with a home screen, four apps and a system pop-up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsageLogTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val yesterday = LocalDate.now().minusDays(1)

    private fun install(name: String, label: String, category: String?) {
        val component = ComponentName(name, "$name.Main")
        val packages = shadowOf(app.packageManager)
        val info = ApplicationInfo().apply { packageName = name; nonLocalizedLabel = label }
        packages.installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = info
            }
        )
        packages.addOrUpdateActivity(
            ActivityInfo().apply { packageName = name; this.name = component.className; applicationInfo = info; exported = true }
        )
        if (category != null) {
            packages.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category); addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
    }

    private fun visit(name: String, fromMinute: Long, minutes: Long, day: LocalDate = yesterday) {
        val start = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val log = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        log.addEvent(name, start + fromMinute * 60_000, UsageEvents.Event.ACTIVITY_RESUMED)
        log.addEvent(name, start + (fromMinute + minutes) * 60_000, UsageEvents.Event.ACTIVITY_PAUSED)
    }

    @Test
    fun theTimeOfEachAppWithoutTheHomeScreenOrPopUps() {
        install("home", "One UI Home", Intent.CATEGORY_HOME)
        install("popup", "Permission controller", null)
        listOf("chrome" to "Chrome", "game" to "Free Fire", "chat" to "WhatsApp", "mail" to "Gmail")
            .forEach { (name, label) -> install(name, label, Intent.CATEGORY_LAUNCHER) }
        visit("home", 0, 200)
        visit("popup", 200, 100)
        visit("chrome", 300, 20)
        visit("game", 320, 58)
        visit("chat", 378, 30)
        visit("mail", 408, 10)
        visit("chrome", 418, 52)

        val log = UsageLog(app)
        val events = log.events(yesterday.minusDays(1))
        assertEquals(mapOf("chrome" to 72 * 60, "game" to 58 * 60, "chat" to 30 * 60, "mail" to 10 * 60), log.timePerApp(events, yesterday))
        assertEquals("Free Fire", log.name("game"))
        assertEquals(LocalDate.now(), log.firstWholeDay(events))
    }

    @Test
    fun keepsFinishedDaysAfterAndroidForgetsThem() {
        val today = LocalDate.now()
        install("chat", "WhatsApp", Intent.CATEGORY_LAUNCHER)
        visit("chat", 700, 5, today.minusDays(4)) // the log starts in the middle of this day
        visit("chat", 60, 30, today.minusDays(3))
        visit("chat", 60, 20, today.minusDays(1))
        val first = ScreenTimeStore(app).catchUp()
        assertEquals(
            mapOf(today.minusDays(3) to mapOf("chat" to 1800), today.minusDays(2) to emptyMap(), today.minusDays(1) to mapOf("chat" to 1200), today to emptyMap()),
            first.days,
        )
        assertEquals(mapOf("chat" to "WhatsApp"), first.names)

        // Android has forgotten everything and the app is gone, but Lipin still knows.
        app.packageManager.let { shadowOf(it).deletePackage("chat") }
        shadowOf(app.getSystemService(UsageStatsManager::class.java)).let { it.javaClass.getMethod("reset").apply { isAccessible = true }.invoke(null) }
        assertEquals(first, ScreenTimeStore(app).catchUp())
    }

    @Test
    fun anUnreadableFileIsPutAsideNotOverwritten() {
        val file = java.io.File(app.filesDir, "screen_time.json")
        file.writeText("{half")
        ScreenTimeStore(app).catchUp()
        assertEquals("{half", java.io.File(app.filesDir, "screen_time.json.unreadable").readText())
    }

    @Test
    fun knowsWhetherUsageAccessIsOn() {
        val ops = shadowOf(app.getSystemService(AppOpsManager::class.java))
        fun set(mode: Int) = ops.setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, mode)
        set(AppOpsManager.MODE_DEFAULT)
        assertFalse(UsageLog(app).allowed)
        set(AppOpsManager.MODE_ALLOWED)
        assertTrue(UsageLog(app).allowed)
    }
}
