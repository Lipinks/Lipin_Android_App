package com.example.helloworld

import android.app.Application
import android.content.ClipboardManager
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
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FamilyGroupTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val link = "https://aratt.ai/join/AbC-12_x"

    @Before
    fun failLikeARealPhone() = shadowOf(app).checkActivities(true)

    private fun install(name: String, filter: IntentFilter) {
        val page = ComponentName(ARATTAI_APP, "$ARATTAI_APP.$name")
        shadowOf(app.packageManager).addActivityIfNotPresent(page)
        shadowOf(app.packageManager).addIntentFilterForActivity(page, filter)
    }

    private fun installChats() = install("Home", IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })

    private fun installLinks() = install(
        "Links",
        IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("https")
        },
    )

    @Test
    fun findsTheLinkInWhatYouPaste() {
        assertEquals(link, FamilyGroup.link(link))
        assertEquals(link, FamilyGroup.link("  aratt.ai/join/AbC-12_x\n"))
        assertEquals(link, FamilyGroup.link("Join my group on Arattai: http://Aratt.ai/join/AbC-12_x."))
        assertEquals("https://web.arattai.in/x?a=1", FamilyGroup.link("https://web.arattai.in/x?a=1"))
    }

    @Test
    fun nothingElseIsALink() {
        listOf("", "Family", "https://aratt.ai", "https://aratt.ai/", "https://chat.whatsapp.com/AbC", "https://notaratt.ai/join/x", "https://my-aratt.ai/x")
            .forEach { assertNull(it, FamilyGroup.link(it)) }
    }

    @Test
    fun opensTheGroup() {
        installChats()
        installLinks()
        AppSettings.setFamilyGroupLink(app, link)
        assertTrue(openFamilyGroup(app))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(ARATTAI_APP, opened.`package`)
        assertEquals(link, opened.dataString)
        assertNull(shadowOf(app).nextStartedActivity) // and nothing on top of it
    }

    @Test
    fun withoutALinkOrIfItWontOpenYouGetTheChats() {
        installChats()
        listOf("", "Family", link).forEach {
            AppSettings.setFamilyGroupLink(app, it)
            assertTrue(openFamilyGroup(app))
            assertEquals("$ARATTAI_APP.Home", shadowOf(app).nextStartedActivity.component?.className)
        }
    }

    @Test
    fun withoutArattaiNothingOpens() {
        AppSettings.setFamilyGroupLink(app, link)
        assertFalse(openFamilyGroup(app))
        assertFalse(tellFamilyGroup(app, "Reached"))
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(copied())
    }

    private fun copied(): String? = app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()

    private fun installSharing() = install(
        "Share",
        IntentFilter(Intent.ACTION_SEND).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataType("text/plain")
        },
    )

    @Test
    fun yourMessageIsCopiedForTheGroup() {
        installLinks()
        installSharing()
        AppSettings.setFamilyGroupLink(app, link)
        assertTrue(tellFamilyGroup(app, "Reached office, 9:42 AM 👍"))
        assertEquals(link, shadowOf(app).nextStartedActivity.dataString)
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals("Reached office, 9:42 AM 👍", copied())
        assertEquals(FamilyGroup.COPIED, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun withoutALinkOrIfItWontOpenTheMessageIsReadyOnTheSharePage() {
        installSharing()
        listOf("", link).forEach {
            AppSettings.setFamilyGroupLink(app, it)
            assertTrue(tellFamilyGroup(app, "Reached"))
            assertEquals("Reached", shadowOf(app).nextStartedActivity.getStringExtra(Intent.EXTRA_TEXT))
            assertNull(copied()) // what you had copied is left alone
        }
    }

    @Test
    fun theNotificationOpensTheGroupToo() {
        installLinks()
        AppSettings.setFamilyGroupLink(app, link)
        val tapped = Intent(app, TellFamilyActivity::class.java).putExtra("time", "09:42")
        val screen = Robolectric.buildActivity(TellFamilyActivity::class.java, tapped).create().get()
        assertEquals(link, shadowOf(screen).nextStartedActivity.dataString)
        assertEquals("Reached office, 9:42 AM 👍", copied())
    }
}
