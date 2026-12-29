package com.example.helloworld

import android.app.Application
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
        assertTrue(openFamilyGroup(app, link))
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(ARATTAI_APP, opened.`package`)
        assertEquals(link, opened.dataString)
        assertNull(shadowOf(app).nextStartedActivity) // and nothing on top of it
    }

    @Test
    fun withoutALinkOrIfItWontOpenYouGetTheChats() {
        installChats()
        listOf(null, link).forEach {
            assertTrue(openFamilyGroup(app, it))
            assertEquals("$ARATTAI_APP.Home", shadowOf(app).nextStartedActivity.component?.className)
        }
    }

    @Test
    fun withoutArattaiNothingOpens() {
        assertFalse(openFamilyGroup(app, link))
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
