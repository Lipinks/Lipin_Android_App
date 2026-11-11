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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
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
 * of 2026 or for one month. Reads only what the Tasks tab already loaded.
 */
@Composable
fun TaskAnalytics(data: TaskData, month: YearMonth?, onSelectMonth: (YearMonth?) -> Unit) {
    val stats = remember(data, month) { TaskStats(data, month) }
    val periodName = month?.month?.getDisplayName(TextStyle.FULL, Locale.ENGLISH) ?: "${SheetConfig.FIRST_DAY.year}"
    val sidePadding = Modifier.padding(horizontal = 16.dp)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        stats.current?.let { current -> item { CurrentTaskCard(current, sidePadding) } }
        item { PeriodPicker(month, onSelectMonth) }
        if (stats.totals.isEmpty()) {
            item {
                AnalyticsCard("🗂️", "Days per task", sidePadding) {
                    Text(
                        text = "No tasks in $periodName yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            item { SummaryCard(stats, if (month == null) "$periodName so far" else periodName, sidePadding) }
            item {
                AnalyticsCard("🗂️", "Days per task", sidePadding) {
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
private fun CurrentTaskCard(current: CurrentTask, modifier: Modifier = Modifier) {
    val fill = current.color ?: NO_FILL
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = fill,
        contentColor = textOn(fill),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("NOW ON", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(current.task, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${dayCount(current.daysInARow)} in a row since ${current.since.format(SINCE)} · " +
                    "${dayCount(current.totalDays)} in ${SheetConfig.FIRST_DAY.year}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** The whole year first, then each month. */
@Composable
private fun PeriodPicker(selected: YearMonth?, onSelect: (YearMonth?) -> Unit) {
    val months = remember { (1..12).map { YearMonth.of(SheetConfig.FIRST_DAY.year, it) } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected?.let { (it.monthValue - 1).coerceAtLeast(0) } ?: 0)
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text("All ${SheetConfig.FIRST_DAY.year}") },
            )
        }
        items(months) { month ->
            FilterChip(
                selected = month == selected,
                onClick = { onSelect(month) },
                label = { Text(month.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) },
            )
        }
    }
}

/** Days and tasks in the period, and one bar split by each task's share of the days. */
@Composable
private fun SummaryCard(stats: TaskStats, title: String, modifier: Modifier = Modifier) {
    AnalyticsCard("📅", title, modifier) {
        Row {
            SummaryNumber(stats.daysLogged.toString(), "days with a task", Modifier.weight(1f))
            SummaryNumber(stats.totals.size.toString(), if (stats.totals.size == 1) "task" else "tasks", Modifier.weight(1f))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp)),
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

@Composable
private fun SummaryNumber(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(dayCount(total.days), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier
                .fillMaxWidth((total.days.toFloat() / most).coerceIn(0.02f, 1f))
                .height(10.dp)
                .clip(barShape)
                .background(fill)
                .border(1.dp, edge, barShape)
        )
        Text(
            text = "${share(total.days, daysLogged)} · " + if (total.stretches == 1) {
                "one stretch, ${formatRun(total.longest)}"
            } else {
                "${total.stretches} stretches · longest ${dayCount(total.longest.days)} (${formatRun(total.longest)})"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
