package com.example.helloworld

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

enum class ChartKind { BARS, LINE }

private val TAPPED_DATE = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

/**
 * One month of times: day of the month along the bottom, time of day up the side, and a
 * dashed line at the average. Tap a bar or point to see its exact time.
 */
@Composable
fun TimeChart(
    points: List<ChartPoint>,
    month: YearMonth,
    kind: ChartKind,
    color: Color,
    average: Int?,
    modifier: Modifier = Modifier,
    /** Labels up the side; times of day by default, or durations for hours slept. */
    axisLabel: (Int) -> String = ::formatAxisClock,
    /** The tapped bar's value. */
    valueLabel: (Int) -> String = ::formatClock,
) {
    if (points.isEmpty()) {
        Text(
            text = "No times entered for this month yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(vertical = 24.dp),
        )
        return
    }

    var selected by remember(points) { mutableStateOf<ChartPoint?>(null) }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val highlight = MaterialTheme.colorScheme.onSurface
    val daysInMonth = month.lengthOfMonth()
    val axis = remember(points, average) { AxisRange.around(points.map { it.minutes } + listOfNotNull(average)) }

    Column(modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .pointerInput(points) {
                    detectTapGestures { tap ->
                        val left = LEFT_GUTTER.toPx()
                        val slot = (size.width - left) / daysInMonth
                        val day = ((tap.x - left) / slot).toInt() + 1
                        selected = points
                            .minByOrNull { abs(it.date.dayOfMonth - day) }
                            ?.takeIf { abs(it.date.dayOfMonth - day) <= 1 }
                    }
                },
        ) {
            val left = LEFT_GUTTER.toPx()
            val top = 8.dp.toPx()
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
                drawText(label, topLeft = Offset(left - label.size.width - 6.dp.toPx(), yy - label.size.height / 2f))
                line += axis.step
            }

            // Day numbers along the bottom.
            for (day in listOf(1, 5, 10, 15, 20, 25, 30).filter { it <= daysInMonth }) {
                val label = measurer.measure(day.toString(), labelStyle)
                drawText(label, topLeft = Offset(x(day) - label.size.width / 2f, size.height - label.size.height))
            }

            // Dashed average line.
            if (average != null) {
                drawLine(
                    color = color.copy(alpha = 0.7f),
                    start = Offset(left, y(average)),
                    end = Offset(size.width, y(average)),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                )
            }

            when (kind) {
                ChartKind.BARS -> {
                    val barWidth = slot * 0.62f
                    val baseline = top + chartHeight
                    points.forEach { point ->
                        val yy = y(point.minutes)
                        drawRoundRect(
                            color = if (point == selected) highlight else color,
                            topLeft = Offset(x(point.date.dayOfMonth) - barWidth / 2f, yy),
                            size = Size(barWidth, baseline - yy),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }
                ChartKind.LINE -> {
                    val path = Path()
                    points.forEachIndexed { i, point ->
                        val px = x(point.date.dayOfMonth)
                        val py = y(point.minutes)
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    points.forEach { point ->
                        val isSelected = point == selected
                        drawCircle(
                            color = if (isSelected) highlight else color,
                            radius = (if (isSelected) 5.5.dp else 3.5.dp).toPx(),
                            center = Offset(x(point.date.dayOfMonth), y(point.minutes)),
                        )
                    }
                }
            }
        }
        Text(
            text = selected?.let { "${it.date.format(TAPPED_DATE)}: ${valueLabel(it.minutes)}" }
                ?: "Tap a ${if (kind == ChartKind.BARS) "bar" else "point"} to see its value",
            style = MaterialTheme.typography.labelLarge,
            color = if (selected != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        )
    }
}

private val LEFT_GUTTER = 48.dp

/** The time span shown up the side of a chart, with a tidy step between grid lines. */
private data class AxisRange(val min: Int, val max: Int, val step: Int) {
    companion object {
        fun around(values: List<Int>): AxisRange {
            val low = values.min()
            val high = values.max()
            val span = high - low
            val step = when {
                span <= 120 -> 30
                span <= 360 -> 60
                else -> 120
            }
            val min = Math.floorDiv(low - step / 2, step) * step
            val max = -Math.floorDiv(-(high + step / 2), step) * step
            return AxisRange(min, if (max > min) max else min + step, step)
        }
    }
}
