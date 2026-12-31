package com.example.helloworld

import android.app.Application
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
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

    /** Lipin can't see whether the link opened the group, so a second try is taken to mean it didn't. */
    @Test
    fun tellingThemAgainSoonAfterGoesToTheSharePage() {
        fun opened() = shadowOf(app).nextStartedActivity
        installLinks()
        installSharing()
        AppSettings.setFamilyGroupLink(app, link)
        val first = 1_800_000_000_000L
        val soon = FamilyGroup.SECOND_TRY_MS
        assertTrue(tellFamilyGroup(app, "Reached", first))
        assertEquals(link, opened().dataString)
        listOf(first + soon.first, first + 60_000, first + soon.last).forEach { again ->
            assertTrue(tellFamilyGroup(app, "Reached again", again))
            assertEquals("Reached again", opened().getStringExtra(Intent.EXTRA_TEXT))
            assertNull(opened())
            assertEquals("Reached", copied()) // the share page has the message itself
        }
        // Sharing your location has nothing to send, so it always opens the group.
        assertTrue(openFamilyGroup(app))
        assertEquals(link, opened().dataString)

        // Later the link is tried again, and so is another link at once.
        val later = first + soon.last + 1
        assertTrue(tellFamilyGroup(app, "Reached", later))
        assertEquals(link, opened().dataString)
        AppSettings.setFamilyGroupLink(app, "https://aratt.ai/join/New")
        assertTrue(tellFamilyGroup(app, "Reached", later + 60_000))
        assertEquals("https://aratt.ai/join/New", opened().dataString)
        // A double tap opens the group twice, and a clock that was set back isn't "soon after".
        listOf(later + 60_000 + soon.first - 1, first).forEach { at ->
            assertTrue(tellFamilyGroup(app, "Reached", at))
            assertEquals("https://aratt.ai/join/New", opened().dataString)
        }
    }

    /** A link that won't open leaves no mark, so the next try isn't mistaken for a second one. */
    @Test
    fun onlyAnOpenedLinkCountsAsTheFirstTry() {
        installSharing()
        AppSettings.setFamilyGroupLink(app, link)
        assertTrue(tellFamilyGroup(app, "Reached", 1_800_000_000_000L))
        assertEquals("Reached", shadowOf(app).nextStartedActivity.getStringExtra(Intent.EXTRA_TEXT))
        installLinks()
        assertTrue(tellFamilyGroup(app, "Reached", 1_800_000_060_000L))
        assertEquals(link, shadowOf(app).nextStartedActivity.dataString)
    }

    /** Every exclude in a rule file, as "section domain path". */
    private fun leftOut(rules: Int): Set<String> {
        val parser = app.resources.getXml(rules)
        val found = mutableSetOf<String>()
        var section = ""
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "exclude") found += "$section ${parser.getAttributeValue(null, "domain")} ${parser.getAttributeValue(null, "path")}"
            else section = parser.name
        }
        return found
    }

    private fun backedUp() = app.getSharedPreferences("lipin_settings", Context.MODE_PRIVATE)
    private fun notBackedUp() = app.getSharedPreferences(AppSettings.PRIVATE_FILE, Context.MODE_PRIVATE)

    /** Anyone with the link can join, so it's in a file that backups and a move to a new phone leave out. */
    @Test
    fun theLinkStaysOutOfBackups() {
        val file = "sharedpref ${AppSettings.PRIVATE_FILE}.xml"
        assertEquals(setOf("full-backup-content $file"), leftOut(R.xml.backup_rules))
        assertEquals(setOf("cloud-backup $file", "device-transfer $file"), leftOut(R.xml.data_extraction_rules))

        AppSettings.setFamilyGroupLink(app, link)
        AppSettings.setFamilyMessage(app, "Reached")
        assertEquals(link, AppSettings.familyGroupLink(app))
        assertEquals(mapOf("family_group_link" to link), notBackedUp().all)
        assertEquals(mapOf("family_message" to "Reached"), backedUp().all)
    }

    /** It was among the backed-up settings at first. Whatever is read first after the update moves it. */
    @Test
    fun aLinkSavedBeforeMovesOutOfTheBackedUpSettings() {
        val readFirst = listOf<() -> Unit>({ AppSettings.isLockEnabled(app) }, { AppSettings.familyGroupLink(app) }, { AppSettings.setFamilyGroupLink(app, link) })
        readFirst.forEach { read ->
            notBackedUp().edit().clear().commit()
            backedUp().edit().clear().putString("family_group_link", link).putBoolean("fingerprint_unlock", false).commit()
            read()
            assertEquals(mapOf("fingerprint_unlock" to false), backedUp().all)
            assertEquals(link, AppSettings.familyGroupLink(app))
            assertFalse(AppSettings.isLockEnabled(app))
        }
        // If the move was cut short after the link was stored, a newer link isn't overwritten by the old one.
        backedUp().edit().putString("family_group_link", "https://aratt.ai/join/Old").commit()
        assertEquals(link, AppSettings.familyGroupLink(app))
        assertFalse(backedUp().contains("family_group_link"))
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
