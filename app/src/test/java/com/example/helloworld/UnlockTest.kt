package com.example.helloworld

import android.hardware.biometrics.BiometricManager
import android.os.Bundle
import android.os.SystemClock
import androidx.biometric.Fingerprint
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/** Your fingerprint opens the app, and only turns the lock off when you asked for that. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnlockTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun aPhoneWithAFingerprint() {
        Shadow.extract<ShadowBiometricManager>(app.getSystemService(BiometricManager::class.java)).setCanAuthenticate(true)
    }

    @After
    fun close() {
        if (::scenario.isInitialized) scenario.close()
    }

    /** The first page behind the lock: the welcome page, since nobody is signed in here. */
    private fun pages(): Boolean {
        compose.waitForIdle()
        return compose.onAllNodesWithText("Fill in your day as it happens. Everything goes straight into your Google Sheet.").fetchSemanticsNodes().isNotEmpty()
    }

    /** Android hands the saved state back after it has closed the app in the background, however long ago. */
    @Test
    fun reopenedAfterAndroidClosedItTheAppIsLockedAgain() {
        AppSettings.setLockEnabled(app, true)
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        Fingerprint.accepted(first.get())
        assertFalse(locked())
        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()

        val again = Robolectric.buildActivity(MainActivity::class.java).setup(saved)
        assertTrue(locked())
        assertFalse(pages())
        Fingerprint.accepted(again.get())
        assertFalse(locked())
        again.pause().stop().destroy()
    }

    @Test
    fun turningThePhoneKeepsItOpen() {
        open(lock = true)
        scenario.onActivity { Fingerprint.accepted(it) }
        scenario.recreate()
        assertFalse(locked())
        assertTrue(pages())
    }

    /** So nothing loads behind the lock, and a dialog left open can't stay on top of it. */
    @Test
    fun thePagesAreOnlyThereWhileItsUnlocked() {
        open(lock = true)
        assertFalse(pages())
        scenario.onActivity { Fingerprint.accepted(it) }
        assertTrue(pages())
        scenario.moveToState(Lifecycle.State.CREATED)
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 61_000)
        scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue(locked())
        assertFalse(pages())
        scenario.onActivity { Fingerprint.accepted(it) }
        assertTrue(pages())
    }

    private fun open(lock: Boolean) {
        AppSettings.setLockEnabled(app, lock)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun locked(): Boolean {
        compose.waitForIdle()
        return compose.onAllNodesWithText("Lipin is locked").fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun yourFingerprintOpensTheAppAndTheLockStaysOn() {
        open(lock = true)
        assertTrue(locked())
        scenario.onActivity { Fingerprint.accepted(it) }
        assertFalse(locked())
        assertTrue(AppSettings.isLockEnabled(app))
    }

    @Test
    fun cancellingKeepsItLocked() {
        open(lock = true)
        scenario.onActivity { Fingerprint.cancelled(it) }
        assertTrue(locked())
        assertTrue(AppSettings.isLockEnabled(app))
    }

    @Test
    fun turningTheLockOffNeedsYourFingerprint() {
        open(lock = true)
        scenario.onActivity { Fingerprint.accepted(it) }
        val messages = mutableListOf<String?>()
        scenario.onActivity { it.lockSettings.change(false) { message -> messages += message } }
        assertTrue(AppSettings.isLockEnabled(app))
        scenario.onActivity { Fingerprint.cancelled(it) }
        assertTrue(AppSettings.isLockEnabled(app))
        assertEquals(listOf(null), messages)
        scenario.onActivity { it.lockSettings.change(false) { message -> messages += message } }
        scenario.onActivity { Fingerprint.accepted(it) }
        assertFalse(AppSettings.isLockEnabled(app))
        assertEquals("Fingerprint unlock is off. Lipin opens without asking.", messages.last())
    }

    @Test
    fun turnedOnItAsksNextTimeAndThenOpens() {
        open(lock = false)
        assertFalse(locked())
        scenario.onActivity { it.lockSettings.change(true) {} }
        assertFalse(locked())
        scenario.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        assertTrue(locked())
        scenario.onActivity { Fingerprint.accepted(it) }
        assertFalse(locked())
        assertTrue(AppSettings.isLockEnabled(app))
    }

    @Test
    fun comingBackHalfwayThroughTurningItOffOnlyOpensTheApp() {
        open(lock = true)
        scenario.onActivity { Fingerprint.accepted(it) }
        scenario.onActivity { it.lockSettings.change(false) {} }
        scenario.moveToState(Lifecycle.State.CREATED)
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 61_000)
        scenario.moveToState(Lifecycle.State.RESUMED)
        assertTrue(locked())
        scenario.onActivity { Fingerprint.accepted(it) }
        assertFalse(locked())
        assertTrue(AppSettings.isLockEnabled(app))
    }
}
