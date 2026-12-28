package com.example.helloworld

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons drawn for Lipin, all in one style. They take the colour of whatever they're in. */
object LipinIcons {
    /** Three ticked lines: a day's routine. */
    val Routines: ImageVector by lazy {
        icon("Routines", "M3.8,6.1l1.6,1.6 2.9,-3.1", "M12,6.2h8.2", "M3.8,12.4l1.6,1.6 2.9,-3.1", "M12,12.5h8.2", "M4.2,18.8h3.6", "M12,18.8h8.2")
    }

    /** A wallet. */
    val Expenses: ImageVector by lazy {
        icon(
            "Expenses",
            "M17,8.2V6.1a1.6,1.6 0 0 0 -2,-1.55L5.4,7.1A1.9,1.9 0 0 0 4,8.9",
            "M4,9.4v8.2a2,2 0 0 0 2,2h12a2,2 0 0 0 2,-2v-7.4a2,2 0 0 0 -2,-2H5.2a1.2,1.2 0 0 0 -1.2,1.2z",
            "M16.1,13.9h0.02",
        )
    }

    /** A briefcase. */
    val Tasks: ImageVector by lazy {
        icon(
            "Tasks",
            "M6,8h12a2,2 0 0 1 2,2v7.6a2,2 0 0 1 -2,2H6a2,2 0 0 1 -2,-2V10a2,2 0 0 1 2,-2z",
            "M9,8V6.2a1.7,1.7 0 0 1 1.7,-1.7h2.6A1.7,1.7 0 0 1 15,6.2V8",
            "M4,13h6.2", "M13.8,13H20", "M12,12v2",
        )
    }

    /** A screen with a play button. */
    val Movies: ImageVector by lazy {
        icon("Movies", "M5.6,5h12.8a2,2 0 0 1 2,2v10a2,2 0 0 1 -2,2H5.6a2,2 0 0 1 -2,-2V7a2,2 0 0 1 2,-2z", "M10.3,9.1v5.8l4.7,-2.9z")
    }

    /** Three bars. */
    val Analytics: ImageVector by lazy { icon("Analytics", "M5.5,19.2v-5.4", "M12,19.2V4.8", "M18.5,19.2v-9.4", width = 2.6f) }

    val Clock: ImageVector by lazy {
        icon("Clock", "M12,3.8a8.2,8.2 0 1 0 0,16.4a8.2,8.2 0 1 0 0,-16.4z", "M12,7.6V12l3,1.9")
    }

    val Lock: ImageVector by lazy {
        icon(
            "Lock",
            "M7,10.5h10a2,2 0 0 1 2,2v5.6a2,2 0 0 1 -2,2H7a2,2 0 0 1 -2,-2v-5.6a2,2 0 0 1 2,-2z",
            "M8.2,10.5V7.7a3.8,3.8 0 0 1 7.6,0v2.8",
            "M12,14.4v1.8",
        )
    }

    private fun icon(name: String, vararg paths: String, width: Float = 1.8f): ImageVector =
        ImageVector.Builder(name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            paths.forEach { path ->
                addPath(
                    pathData = addPathNodes(path),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
