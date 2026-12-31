package com.example.helloworld

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private val SINCE = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** For tasks whose cell has no fill colour. */
private val NO_FILL = Color(0xFFCBD5E1)

/**
 * How many days you've spent on each task: the task you're on now, then the totals for the whole
 * of the year or for one month. Reads only what the Tasks tab already loaded.
 */
@Composable
fun TaskAnalytics(data: TaskData, month: YearMonth?) {
    val stats = remember(data, month) { TaskStats(data, month) }
    val periodName = month?.month?.getDisplayName(TextStyle.FULL, Locale.ENGLISH) ?: "${data.year ?: SheetConfig.thisYear}"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        stats.current?.let { current -> item(key = "now") { CurrentTaskCard(current) } }
        if (stats.totals.isEmpty()) {
            item(key = "none") { Section("🗂️", "Days per task") { Note("No tasks in $periodName yet.") } }
        } else {
            item(key = "summary") { SummaryCard(stats, if (month == null) "$periodName so far" else periodName) }
            item(key = "tasks") {
                Section("🗂️", "Days per task") {
                    val most = stats.totals.first().days
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        stats.totals.forEach { TaskTotalRow(it, most, stats.daysLogged) }
                    }
                }
            }
        }
    }
}

/** The last filled day's task, in its own colour. */
@Composable
private fun CurrentTaskCard(current: CurrentTask) {
    val fill = current.color ?: NO_FILL
    Row(
        modifier = Modifier.fillMaxWidth().clip(CARD_SHAPE).background(fill).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = textOn(fill)
        Column(Modifier.weight(1f)) {
            Text("Now on", style = MaterialTheme.typography.labelLarge, color = ink.copy(alpha = 0.75f))
            Text(current.task, style = MaterialTheme.typography.headlineSmall, color = ink)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Since ${current.since.format(SINCE)} · ${dayCount(current.totalDays)} in ${current.since.year}",
                style = MaterialTheme.typography.bodySmall,
                color = ink.copy(alpha = 0.8f),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${current.daysInARow}", style = MaterialTheme.typography.displaySmall, color = ink)
            Text(if (current.daysInARow == 1) "day in a row" else "days in a row", style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.8f))
        }
    }
}

/** Days and tasks in the period, and one bar split by each task's share of the days. */
@Composable
private fun SummaryCard(stats: TaskStats, title: String) {
    Section("📅", title) {
        Row {
            Stat(stats.daysLogged.toString(), "days with a task", Modifier.weight(1f))
            Stat(stats.totals.size.toString(), if (stats.totals.size == 1) "task" else "tasks", Modifier.weight(1f))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(CircleShape),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            stats.totals.forEach { total ->
                Box(
                    Modifier
                        .weight(total.days.toFloat())
                        .fillMaxHeight()
                        .background(total.color ?: NO_FILL)
                )
            }
        }
    }
}

/** One task: its days, a bar against the busiest task, and its share and stretches. */
@Composable
private fun TaskTotalRow(total: TaskTotal, most: Int, daysLogged: Int) {
    val fill = total.color ?: NO_FILL
    val edge = lerp(fill, Color.Black, 0.25f)
    val barShape = RoundedCornerShape(5.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(fill)
                    .border(1.dp, edge, CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = total.task,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(dayCount(total.days), style = MaterialTheme.typography.titleSmall)
        }
        Box(
            Modifier
                .fillMaxWidth((total.days.toFloat() / most).coerceIn(0.02f, 1f))
                .height(8.dp)
                .clip(barShape)
                .background(fill)
                .border(1.dp, edge, barShape)
        )
        Note(
            text = "${share(total.days, daysLogged)} · " + if (total.stretches == 1) {
                "one stretch, ${formatRun(total.longest)}"
            } else {
                "${total.stretches} stretches · longest ${dayCount(total.longest.days)} (${formatRun(total.longest)})"
            },
        )
    }
}

private fun dayCount(days: Int) = if (days == 1) "1 day" else "$days days"

private fun share(days: Int, of: Int): String {
    val percent = days * 100.0 / of
    return if (percent < 1) "<1%" else "${percent.roundToInt()}%"
}

/** Dark text on light task colours, white on dark ones. */
private fun textOn(fill: Color): Color = if (fill.luminance() > 0.5f) Color(0xFF1F2937) else Color.White
