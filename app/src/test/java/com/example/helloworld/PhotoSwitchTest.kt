package com.example.helloworld

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** A place on the screen that gets another picture shows that one, not the one it had. */
class PhotoSwitchTest : ScreensTest("light") {

    private fun picture(name: String, color: Int) = File(compose.activity.filesDir, name).apply {
        val bitmap = Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun ImageBitmap.colorAt(x: Float, y: Float) = asAndroidBitmap().let { it.getPixel((it.width * x).toInt(), (it.height * y).toInt()) }

    @Test
    fun anotherFileShowsItsOwnPicture() {
        val red = picture("red.png", 0xFFFF0000.toInt())
        val blue = picture("blue.png", 0xFF0000FF.toInt())
        var file by mutableStateOf(red)
        var shown: ImageBitmap? = null
        compose.setContent { shown = OutfitPhotos.remember(file, 30) }
        fun shows(color: Int?) {
            until { shown?.colorAt(0.5f, 0.5f) == color }
        }
        shows(0xFFFF0000.toInt())
        file = blue
        shows(0xFF0000FF.toInt())
        file = red // already loaded once
        shows(0xFFFF0000.toInt())
        file = File(compose.activity.filesDir, "gone.png")
        shows(null)
    }

    @Test
    fun changingTheMonthChangesThePosters() {
        // 27 December and 22 November are the same square of the calendar.
        val december = LocalDate.of(2026, 12, 27)
        val november = LocalDate.of(2026, 11, 22)
        movies.show(MovieYear(mapOf(december to listOf(Watched("The Untouchables")), november to listOf(Watched("The Green Mile")))))
        movies.selectMonth(YearMonth.of(2026, 12))
        open()
        tap("Movies")
        /** The colour near the bottom corner of a day's poster, clear of its name. */
        fun color(day: String): String {
            shoot("18-movies-month")
            val screen = BitmapFactory.decodeFile("build/screens/light/18-movies-month.png")
            val place = compose.onNodeWithContentDescription(day).fetchSemanticsNode().boundsInRoot
            return Integer.toHexString(screen.getPixel((place.left + place.width * 0.85f).toInt(), (place.top + place.height * 0.9f).toInt()))
        }
        until { listOf("/film0.png", "/film2.png").all { movies.picture(it, Tmdb.POSTER) != null } }
        assertEquals("ff7b2d3b", color("Sunday, 27 December: The Untouchables"))
        movies.selectMonth(YearMonth.of(2026, 11))
        assertEquals("ff2f5d50", color("Sunday, 22 November: The Green Mile"))
        movies.selectMonth(YearMonth.of(2026, 12))
        assertEquals("ff7b2d3b", color("Sunday, 27 December: The Untouchables"))
    }
}
