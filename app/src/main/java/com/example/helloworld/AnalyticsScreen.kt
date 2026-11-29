package com.example.helloworld

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val WAKE_UP_COLOR = Color(0xFFF59E0B)
private val SLEEP_COLOR = Color(0xFF6366F1)
private val OFFICE_IN_COLOR = Color(0xFF14B8A6)
private val OFFICE_OUT_COLOR = Color(0xFFF43F5E)
private val SLEEP_HOURS_COLOR = Color(0xFF8B5CF6)

private val LAST_HAPPY_DATE = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

/** Month-by-month charts and summaries, read from the DR 2026 tab. Never changes the sheet. */
@Composable
fun AnalyticsScreen(viewModel: AnalyticsViewModel) {
    Scaffold(
        topBar = { AnalyticsHeader(refreshing = viewModel.refreshing, onRefresh = viewModel::reload) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val state = viewModel.state) {
                AnalyticsState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is AnalyticsState.Failed -> MessageCard(
                    emoji = "⚠️",
                    title = "Couldn't load analytics",
                    body = state.message,
                    actionLabel = "Try again",
                    onAction = viewModel::reload,
                    modifier = Modifier.align(Alignment.Center),
                )
                is AnalyticsState.Ready -> {
                    val month = viewModel.month
                    val stats = remember(state.records, month) {
                        MonthStats(month, state.records, SheetConfig.logicalToday())
                    }
                    AnalyticsContent(stats = stats, error = viewModel.error, onMonthSelected = viewModel::selectMonth)
                }
            }
        }
    }
}

@Composable
private fun AnalyticsHeader(refreshing: Boolean, onRefresh: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(HeaderGradient))
            .statusBarsPadding()
            .padding(start = 24.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Analytics",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "From your ${SheetConfig.TAB_NAME} tab",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
            if (refreshing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(12.dp)
                        .size(24.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reload from sheet", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun AnalyticsContent(stats: MonthStats, error: String?, onMonthSelected: (YearMonth) -> Unit) {
    val monthName = stats.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    val sides = Modifier.padding(horizontal = 16.dp)
    // Swiping sideways on a monthly chart or the calendar shows the month before or after.
    val swipeMonth = sides.swipeMonths(stats.month, onMonthSelected)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { MonthPicker(selected = stats.month, onSelect = onMonthSelected) }
        if (error != null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = sides.fillMaxWidth(),
                ) {
                    Text("Couldn't refresh, showing earlier data. $error", modifier = Modifier.padding(16.dp))
                }
            }
        }
        item { StatTiles(stats = stats, modifier = sides) }
        item { ChartCard("⏰", "Wake-up time", stats.wakeUp, stats.month, ChartKind.BARS, WAKE_UP_COLOR, swipeMonth) }
        item { ChartCard("🌙", "Sleep time", stats.sleep, stats.month, ChartKind.BARS, SLEEP_COLOR, swipeMonth) }
        item {
            ChartCard(
                emoji = "🛌",
                title = "Sleep hours",
                points = stats.sleepHours,
                month = stats.month,
                kind = ChartKind.BARS,
                color = SLEEP_HOURS_COLOR,
                modifier = swipeMonth,
                axisLabel = ::formatHoursAxis,
                valueLabel = ::formatDuration,
            )
        }
        item { ChartCard("🏢", "Office check-in", stats.officeIn, stats.month, ChartKind.BARS, OFFICE_IN_COLOR, swipeMonth) }
        item { ChartCard("🏠", "Office check-out", stats.officeOut, stats.month, ChartKind.BARS, OFFICE_OUT_COLOR, swipeMonth) }
        item { HappyCard(stats = stats, monthName = monthName, modifier = sides) }
        item { HappyCalendar(stats = stats, monthName = monthName, today = SheetConfig.logicalToday(), modifier = swipeMonth) }
        item { SeCard(stats = stats, monthName = monthName, modifier = sides) }
    }
}

private val HAPPY_COLOR = Color(0xFFF59E0B).copy(alpha = 0.28f)
private val SE_COLOR = Color(0xFF38BDF8).copy(alpha = 0.30f)

/** The selected month as a calendar (Monday first): happy days 😃, SE days ❄️, both side by side. */
@Composable
private fun HappyCalendar(stats: MonthStats, monthName: String, today: LocalDate, modifier: Modifier = Modifier) {
    val month = stats.month
    val happyDates = remember(stats) { stats.days.filter { it.happy }.map { it.date }.toSet() }
    val seDates = remember(stats) { stats.days.filter { it.se }.map { it.date }.toSet() }
    val blanksBefore = month.atDay(1).dayOfWeek.value - 1 // Monday = 1
    val weeks = (blanksBefore + month.lengthOfMonth() + 6) / 7

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(HAPPY_COLOR),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("📅", fontSize = 18.sp)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "Happy days in $monthName",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "😃 ${happyDates.size}   ❄️ ${seDates.size}",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row {
                listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { day ->
                    Text(
                        text = day,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            for (week in 0 until weeks) {
                Row {
                    for (weekday in 0 until 7) {
                        val dayNumber = week * 7 + weekday - blanksBefore + 1
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .padding(2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (dayNumber in 1..month.lengthOfMonth()) {
                                val date = month.atDay(dayNumber)
                                CalendarDay(
                                    day = dayNumber,
                                    happy = date in happyDates,
                                    se = date in seDates,
                                    isToday = date == today,
                                    isFuture = date.isAfter(today),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDay(day: Int, happy: Boolean, se: Boolean, isToday: Boolean, isFuture: Boolean) {
    val todayRing = if (isToday) {
        Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
    } else {
        Modifier
    }
    val fill: Brush? = when {
        happy && se -> Brush.linearGradient(listOf(HAPPY_COLOR, SE_COLOR))
        happy -> SolidColor(HAPPY_COLOR)
        se -> SolidColor(SE_COLOR)
        else -> null
    }
    val emojis = (if (happy) "😃" else "") + (if (se) "❄️" else "")
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .then(if (fill != null) Modifier.background(fill) else Modifier)
            .then(todayRing),
        contentAlignment = Alignment.Center,
    ) {
        if (emojis.isNotEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(emojis, fontSize = if (happy && se) 11.sp else 14.sp, lineHeight = 16.sp)
                Text(day.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Text(
                text = day.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.alpha(if (isFuture) 0.35f else 0.9f),
            )
        }
    }
}

/** SE days (column AD) this month, and in the whole year, side by side. */
@Composable
private fun SeCard(stats: MonthStats, monthName: String, modifier: Modifier = Modifier) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = SE_COLOR.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier
                .padding(vertical = 16.dp, horizontal = 8.dp)
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HappyHalf(
                emoji = "❄️",
                value = stats.seDays.toString(),
                label = "SE day${if (stats.seDays == 1) "" else "s"} in $monthName",
                note = null,
                modifier = Modifier.weight(1f),
            )
            VerticalDivider(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            )
            HappyHalf(
                emoji = "🗓️",
                value = stats.yearSeDays.toString(),
                label = "SE day${if (stats.yearSeDays == 1) "" else "s"} in ${SheetConfig.FIRST_DAY.year}",
                note = null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun MonthPicker(selected: YearMonth, onSelect: (YearMonth) -> Unit) {
    val months = remember { (1..12).map { YearMonth.of(SheetConfig.FIRST_DAY.year, it) } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (selected.monthValue - 2).coerceAtLeast(0))
    // Keep the chosen month in view when it changes by swiping a chart.
    LaunchedEffect(selected) { listState.animateScrollToItem((selected.monthValue - 2).coerceAtLeast(0)) }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(months) { month ->
            FilterChip(
                selected = month == selected,
                onClick = { onSelect(month) },
                label = { Text(month.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)) },
            )
        }
    }
}

/**
 * Three side by side: happy days this month, days since the last happy day, and the longest run
 * without a happy day this month. Below, the longest run of the whole year so far.
 */
@Composable
private fun HappyCard(stats: MonthStats, monthName: String, modifier: Modifier = Modifier) {
    val since = stats.daysSinceLastHappy
    val last = stats.lastHappyDay
    val monthRun = stats.longestNonHappyInMonth
    val yearRun = stats.longestNonHappyInYear
    val dividerColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.15f)
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(vertical = 16.dp, horizontal = 8.dp)) {
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HappyHalf(
                    emoji = "😃",
                    value = stats.happyDays.toString(),
                    label = "happy day${if (stats.happyDays == 1) "" else "s"} in $monthName",
                    note = null,
                    modifier = Modifier.weight(1f),
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    color = dividerColor,
                )
                HappyHalf(
                    emoji = "⏳",
                    value = when (since) {
                        null -> "–"
                        0L -> "Today"
                        else -> since.toString()
                    },
                    label = when (since) {
                        null -> "no happy days yet in ${SheetConfig.FIRST_DAY.year}"
                        0L -> "is a happy day 🎉"
                        1L -> "day since your last happy day"
                        else -> "days since your last happy day"
                    },
                    note = last?.let { "Last: ${it.format(LAST_HAPPY_DATE)}" },
                    modifier = Modifier.weight(1f),
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    color = dividerColor,
                )
                HappyHalf(
                    emoji = "😐",
                    value = monthRun?.days?.toString() ?: "–",
                    label = "longest run without 😃 in $monthName",
                    note = monthRun?.let(::formatRun),
                    modifier = Modifier.weight(1f),
                )
            }
            if (yearRun != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Longest in ${SheetConfig.FIRST_DAY.year}: ${yearRun.days} day${if (yearRun.days == 1) "" else "s"} " +
                        "without a happy day (${formatRun(yearRun)})",
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(0.85f),
                )
            }
        }
    }
}

@Composable
private fun HappyHalf(emoji: String, value: String, label: String, note: String?, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 26.sp)
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        if (note != null) {
            Text(note, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, modifier = Modifier.alpha(0.8f))
        }
    }
}

@Composable
private fun StatTiles(stats: MonthStats, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("💼", stats.averageOfficeMinutes.asDuration(), "avg in office", Modifier.weight(1f))
            StatTile("⌨️", stats.averageActualWorkMinutes.asDuration(), "avg actual work", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("🍱", stats.averageLunchMinutes.asDuration(), "avg lunch", Modifier.weight(1f))
            StatTile("🍪", stats.averageSnacksMinutes.asDuration(), "avg snacks", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("🚲", stats.cyclingDays.toString(), "cycling days", Modifier.weight(1f))
            StatTile("📖", stats.bookDays.toString(), "reading days", Modifier.weight(1f))
        }
    }
}

private fun Int?.asDuration(): String = this?.let(::formatDuration) ?: "–"

@Composable
internal fun StatTile(emoji: String, value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(emoji, fontSize = 22.sp)
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChartCard(
    emoji: String,
    title: String,
    points: List<ChartPoint>,
    month: YearMonth,
    kind: ChartKind,
    color: Color,
    modifier: Modifier = Modifier,
    axisLabel: (Int) -> String = ::formatAxisClock,
    valueLabel: (Int) -> String = ::formatClock,
) {
    val average = points.averageMinutes()
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 18.sp)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (average != null) {
                    Surface(shape = CircleShape, color = color.copy(alpha = 0.15f)) {
                        Text(
                            text = "avg ${valueLabel(average)}",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            TimeChart(
                points = points,
                month = month,
                kind = kind,
                color = color,
                average = average,
                axisLabel = axisLabel,
                valueLabel = valueLabel,
            )
        }
    }
}
