package com.example.helloworld

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FamilyMessageTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val nineFortyTwo = LocalTime.of(9, 42)

    @Before
    fun failLikeARealPhone() = shadowOf(app).checkActivities(true)

    private fun installArattai() {
        val share = ComponentName(ARATTAI_APP, "$ARATTAI_APP.Share")
        shadowOf(app.packageManager).addActivityIfNotPresent(share)
        shadowOf(app.packageManager).addIntentFilterForActivity(
            share,
            IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            },
        )
    }

    @Test
    fun putsTheTimeInYourWords() {
        assertEquals("Reached office, 9:42 AM 👍", FamilyMessage.text(FamilyMessage.DEFAULT, nineFortyTwo))
        assertEquals("At work since 9:42 AM", FamilyMessage.text(" At work since {Time} ", nineFortyTwo))
        assertEquals("Reached", FamilyMessage.text("Reached", nineFortyTwo))
    }

    @Test
    fun onlyTodaysFirstOfficeInIsNews() {
        val today = LocalDate.of(2026, 12, 29)
        assertTrue(FamilyMessage.isNews(today, today, before = null, after = nineFortyTwo))
        assertFalse(FamilyMessage.isNews(today, today, before = LocalTime.of(9, 40), after = nineFortyTwo)) // corrected
        assertFalse(FamilyMessage.isNews(today.minusDays(1), today, before = null, after = nineFortyTwo)) // an older day
        assertFalse(FamilyMessage.isNews(today, today, before = nineFortyTwo, after = null)) // cleared
        assertFalse(FamilyMessage.isNews(today, today, before = null, after = null)) // something else was saved
    }

    @Test
    fun opensArattaiWithTheMessage() {
        installArattai()
        assertTrue(openArattai(app, "Reached"))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(ARATTAI_APP, opened.`package`)
        assertEquals("Reached", opened.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun withoutArattaiNothingOpens() {
        assertFalse(openArattai(app, "Reached"))
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun theNotificationOpensArattaiAndGoesAway() {
        installArattai()
        FamilyNotification.show(app, nineFortyTwo)
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals("Office in saved: 9:42 AM", shown.extras.getString("android.title"))
        assertEquals("Tell family", shown.actions.single().title)

        // Your words are read when it's tapped, so a change made in between counts.
        AppSettings.setFamilyMessage(app, "Reached at {time}")
        val tapped = shadowOf(shown.actions.single().actionIntent).savedIntent
        assertEquals(TellFamilyActivity::class.java.name, tapped.component?.className)
        val screen = Robolectric.buildActivity(TellFamilyActivity::class.java, tapped).create().get()
        assertEquals("Reached at 9:42 AM", shadowOf(screen).nextStartedActivity.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(screen.isFinishing)
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }

    @Test
    fun anEmptyMessageOrNotificationsOffAsksNothing() {
        shadowOf(manager).setNotificationsEnabled(false)
        FamilyNotification.show(app, nineFortyTwo)
        shadowOf(manager).setNotificationsEnabled(true)
        AppSettings.setFamilyMessage(app, "  ")
        FamilyNotification.show(app, nineFortyTwo)
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }
}
