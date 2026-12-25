package com.example.helloworld

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.flow.map

private val LEFT_GUTTER = 44.dp

/**
 * One month of times: day of the month along the bottom, time of day up the side, and a dashed
 * line at the average. Tap a bar to pick it, and again to let go.
 */
@Composable
fun TimeChart(
    points: List<ChartPoint>,
    month: YearMonth,
    color: Color,
    average: Int?,
    selected: ChartPoint?,
    onSelect: (ChartPoint?) -> Unit,
    modifier: Modifier = Modifier,
    /** Labels up the side; times of day by default, or durations for hours slept. */
    axisLabel: (Int) -> String = ::formatAxisClock,
) {
    if (points.isEmpty()) {
        Note("No times entered for this month yet.", modifier.padding(vertical = 12.dp))
        return
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val averageColor = MaterialTheme.colorScheme.onSurfaceVariant
    val daysInMonth = month.lengthOfMonth()
    val axis = remember(points, average) { AxisRange.around(points.map { it.minutes } + listOfNotNull(average)) }
    val current by rememberUpdatedState(selected)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .pointerInput(points) {
                detectTapGestures { tap ->
                    val left = LEFT_GUTTER.toPx()
                    val slot = (size.width - left) / daysInMonth
                    val day = ((tap.x - left) / slot).toInt() + 1
                    val nearest = points
                        .minByOrNull { abs(it.date.dayOfMonth - day) }
                        ?.takeIf { abs(it.date.dayOfMonth - day) <= 1 }
                    onSelect(if (nearest == current) null else nearest)
                }
            },
    ) {
        val left = LEFT_GUTTER.toPx()
        val top = 7.dp.toPx()
        val bottom = 20.dp.toPx()
        val chartHeight = size.height - top - bottom
        val slot = (size.width - left) / daysInMonth
        fun x(day: Int) = left + slot * (day - 0.5f)
        fun y(minutes: Int) = top + chartHeight * (1f - (minutes - axis.min).toFloat() / (axis.max - axis.min))

        // Horizontal grid lines with time labels.
        var line = axis.min
        while (line <= axis.max) {
            val yy = y(line)
            drawLine(gridColor, Offset(left, yy), Offset(size.width, yy), strokeWidth = 1.dp.toPx())
            val label = measurer.measure(axisLabel(line), labelStyle)
            drawText(label, topLeft = Offset(left - label.size.width - 8.dp.toPx(), yy - label.size.height / 2f))
            line += axis.step
        }

        // Day numbers along the bottom.
        for (day in listOf(1, 5, 10, 15, 20, 25, 30).filter { it <= daysInMonth }) {
            val label = measurer.measure(day.toString(), labelStyle)
            drawText(label, topLeft = Offset(x(day) - label.size.width / 2f, size.height - label.size.height))
        }

        // Rounded at the top, flat on the line. With one picked, the rest step back.
        val barWidth = slot * 0.66f
        val baseline = top + chartHeight
        val corner = CornerRadius(3.dp.toPx())
        points.forEach { point ->
            val yy = y(point.minutes)
            val bar = Path().apply {
                addRoundRect(RoundRect(Rect(Offset(x(point.date.dayOfMonth) - barWidth / 2f, yy), Size(barWidth, baseline - yy)), topLeft = corner, topRight = corner))
            }
            drawPath(bar, if (selected == null || point == selected) color else color.copy(alpha = 0.3f))
        }

        // The average, over the bars so it can be read against each one.
        if (average != null) {
            drawLine(
                color = averageColor,
                start = Offset(left, y(average)),
                end = Offset(size.width, y(average)),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
        }
    }
}

/** The time span shown up the side of a chart, with a tidy step between grid lines. */
private data class AxisRange(val min: Int, val max: Int, val step: Int) {
    companion object {
        fun around(values: List<Int>): AxisRange {
            val low = values.min()
            val high = values.max()
            val span = high - low
            val step = when {
                span <= 60 -> 30
                span <= 240 -> 60
                else -> 120
            }
            val min = Math.floorDiv(low - step / 2, step) * step
            val max = -Math.floorDiv(-(high + step / 2), step) * step
            return AxisRange(min, if (max > min) max else min + step, step)
        }
    }
}
