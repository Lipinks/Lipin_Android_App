package com.example.helloworld

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The IMDb button opens the IMDb app, and the browser on a phone without it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImdbTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val page = "https://www.imdb.com/title/tt0120689/"

    @Before
    fun failLikeARealPhone() = shadowOf(app).checkActivities(true)

    /** Installs an app that opens web pages. */
    private fun install(packageName: String) {
        val name = ComponentName(packageName, "$packageName.Main")
        shadowOf(app.packageManager).addActivityIfNotPresent(name)
        shadowOf(app.packageManager).addIntentFilterForActivity(
            name,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("https")
            },
        )
    }

    @Test
    fun opensTheImdbAppEvenWithABrowserThere() {
        install("com.android.chrome")
        install(IMDB_APP)
        openImdb(app, "tt0120689")
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(IMDB_APP, opened.`package`)
        assertEquals(page, opened.dataString)
    }

    @Test
    fun withoutItTheBrowserOpens() {
        install("com.android.chrome")
        openImdb(app, "tt0120689")
        val opened = shadowOf(app).nextStartedActivity
        assertNull(opened.`package`)
        assertEquals(page, opened.dataString)
    }

    @Test
    fun withNeitherNothingBreaks() {
        openImdb(app, "tt0120689")
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
