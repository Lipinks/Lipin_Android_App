package com.example.helloworld

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.map

private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

/** Month-by-month charts and summaries, read from the DR 2026 tab. Never changes the sheet. */
@Composable
fun AnalyticsScreen(viewModel: AnalyticsViewModel) {
    // Coming back from the phone's settings, or later in the day, shows the latest.
    LifecycleResumeEffect(viewModel) {
        viewModel.loadScreenTime()
        onPauseOrDispose {}
    }
    PageFrame(
        header = {
            PageHeader(
                title = "Routine analytics",
                actions = {
                    RefreshButton(viewModel.refreshing && viewModel.state is AnalyticsState.Ready, viewModel::reload)
                    OthersButton()
                },
            ) {
                MonthStrip(viewModel.month, onSelect = { month -> if (month != null) viewModel.selectMonth(month) })
            }
        },
    ) {
        when (val state = viewModel.state) {
            AnalyticsState.Loading -> LoadingCards(heights = listOf(170.dp, 230.dp, 230.dp, 230.dp))
            is AnalyticsState.Failed -> MessageCard(
                emoji = "⚠️",
                title = "Couldn't load analytics",
                body = state.message,
                actionLabel = "Try again",
                onAction = viewModel::reload,
            )
            is AnalyticsState.Ready -> {
                val month = viewModel.month
                val stats = remember(state.records, month) {
                    MonthStats(month, state.records, SheetConfig.logicalToday())
                }
                // Today's apps belong to this month's page.
                val screenTime = viewModel.screenTime.takeIf { month == YearMonth.from(SheetConfig.logicalToday()) }
                AnalyticsContent(stats, viewModel.error, screenTime)
            }
        }
    }
}

@Composable
private fun AnalyticsContent(stats: MonthStats, error: String?, screenTime: ScreenTimeState?) {
    val monthName = stats.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    val lipin = MaterialTheme.lipin
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (error != null) item(key = "error") { ErrorBanner(error) }
        item(key = "averages") { Averages(stats) }
        if (screenTime != null) item(key = "top apps") { TopAppsCard(screenTime) }
        item(key = "wake up", contentType = "chart") { ChartCard("⏰", "Wake-up time", stats.wakeUp, stats.month, lipin.wakeUp) }
        item(key = "sleep", contentType = "chart") { ChartCard("🌙", "Sleep time", stats.sleep, stats.month, lipin.sleep) }
        item(key = "sleep hours", contentType = "chart") {
            ChartCard(
                emoji = "🛌",
                title = "Sleep hours",
                points = stats.sleepHours,
                month = stats.month,
                color = lipin.sleepHours,
                axisLabel = ::formatHoursAxis,
                valueLabel = ::formatDuration,
            )
        }
        item(key = "office in", contentType = "chart") { ChartCard("🏢", "Office check-in", stats.officeIn, stats.month, lipin.officeIn) }
        item(key = "office out", contentType = "chart") { ChartCard("🏠", "Office check-out", stats.officeOut, stats.month, lipin.officeOut) }
        item(key = "lns") { LnsCard(stats, monthName) }
        item(key = "calendar") { LnsMonth(stats, monthName, SheetConfig.logicalToday()) }
    }
}

/** The month's averages and counts, six to a card. */
@Composable
private fun Averages(stats: MonthStats) {
    AppCard(spacing = 16.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(stats.averageOfficeMinutes.asDuration(), "avg in office", Modifier.weight(1f), "💼")
            Stat(stats.averageActualWorkMinutes.asDuration(), "avg actual work", Modifier.weight(1f), "⌨️")
            Stat(stats.averageLunchMinutes.asDuration(), "avg lunch", Modifier.weight(1f), "🍱")
        }
        RowDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(stats.averageSnacksMinutes.asDuration(), "avg snacks", Modifier.weight(1f), "🍪")
            Stat(stats.cyclingDays.toString(), if (stats.cyclingDays == 1) "cycling day" else "cycling days", Modifier.weight(1f), "🚲")
            Stat(stats.bookDays.toString(), if (stats.bookDays == 1) "reading day" else "reading days", Modifier.weight(1f), "📖")
        }
    }
}

/** Today's three most used apps, with bars against the longest. Asks for "Usage access" until it's on. */
@Composable
private fun TopAppsCard(state: ScreenTimeState) {
    Section("📱", "Top apps today") {
        when (state) {
            ScreenTimeState.NotAllowed -> {
                val context = LocalContext.current
                Text(
                    text = "To show your screen time, Lipin needs “Usage access”. Tap Allow and turn it on for Lipin.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                FilledTonalButton(onClick = { openUsageAccess(context) }) { Text("Allow") }
            }
            is ScreenTimeState.Ready -> {
                if (state.apps.isEmpty()) Text("Nothing for a minute or more yet.", style = MaterialTheme.typography.bodyMedium)
                state.apps.forEach { app -> TopAppRow(app, longest = state.apps.first().minutes) }
                Note(
                    when {
                        state.problem != null -> "Not saved to your sheet: ${state.problem}"
                        state.savedUntil != null -> "Saved to your sheet up to ${state.savedUntil.format(SHORT_DAY)}"
                        else -> "Each day's top ${ScreenTime.TOP} goes to your sheet after midnight"
                    }
                )
            }
        }
    }
}

@Composable
private fun TopAppRow(app: AppTime, longest: Int) {
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(app.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(0.34f))
        Spacer(Modifier.width(10.dp))
        ShareLine(app.minutes.toFloat() / longest, MaterialTheme.colorScheme.primary, Modifier.weight(0.42f), height = 10.dp)
        Text(app.minutes.asDuration(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(0.24f))
    }
}

/** Opens the phone's "Usage access" page: Lipin's own where the phone has one, otherwise the list of apps. */
private fun openUsageAccess(context: Context) {
    val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    val own = Intent(list).setData(Uri.fromParts("package", context.packageName, null))
    for (page in listOf(own, list)) {
        try {
            context.startActivity(page)
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next one.
        }
    }
}

/** The selected month as a calendar (Monday first): LNS days are marked ⏳. */
@Composable
private fun LnsMonth(stats: MonthStats, monthName: String, today: LocalDate) {
    val month = stats.month
    val lnsDates = remember(stats) { stats.days.filter { it.lns }.map { it.date }.toSet() }
    val blanksBefore = month.atDay(1).dayOfWeek.value - 1 // Monday = 1
    val weeks = (blanksBefore + month.lengthOfMonth() + 6) / 7

    Section(
        emoji = "📅",
        title = "LNS in $monthName",
        trailing = { Text("⏳ ${lnsDates.size}", style = MaterialTheme.typography.labelLarge) },
    ) {
        Column {
            Row {
                listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { day ->
                    Text(
                        text = day,
                        style = MaterialTheme.typography.labelSmall,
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
                                .aspectRatio(1.05f)
                                .padding(2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (dayNumber in 1..month.lengthOfMonth()) {
                                val date = month.atDay(dayNumber)
                                CalendarDay(
                                    day = dayNumber,
                                    lns = date in lnsDates,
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
private fun CalendarDay(day: Int, lns: Boolean, isToday: Boolean, isFuture: Boolean) {
    val shape = TILE_SHAPE
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .then(if (lns) Modifier.background(MaterialTheme.lipin.lns) else Modifier)
            .then(if (isToday) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (lns) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("⏳", fontSize = 14.sp, lineHeight = 17.sp)
                Text(day.toString(), style = MaterialTheme.typography.labelSmall)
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

/**
 * Three side by side: LNS days this month, days since the last LNS, and the longest run
 * without LNS this month. Below, the longest run of the whole year so far.
 */
@Composable
private fun LnsCard(stats: MonthStats, monthName: String) {
    val since = stats.daysSinceLastLns
    val last = stats.lastLnsDay
    val monthRun = stats.longestWithoutLnsInMonth
    val yearRun = stats.longestWithoutLnsInYear
    val ink = Color.White
    Column(
        modifier = Modifier.fillMaxWidth().clip(CARD_SHAPE).background(HeroBrush).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⏳", fontSize = 40.sp, lineHeight = 48.sp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stats.lnsDays.toString(), style = MaterialTheme.typography.displaySmall, color = ink)
                Text("LNS in $monthName", style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.88f))
            }
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LnsFigure(
                value = when (since) {
                    null -> "–"
                    0L -> "Today 🎉"
                    1L -> "1 day"
                    else -> "$since days"
                },
                label = when (since) {
                    null -> "no LNS yet in ${SheetConfig.FIRST_DAY.year}"
                    0L -> "is LNS"
                    else -> "since your last LNS"
                },
                note = last?.let { "Last: ${it.format(SHORT_DAY)}" },
                modifier = Modifier.weight(1f),
            )
            LnsFigure(
                value = monthRun?.days?.let { if (it == 1) "1 day" else "$it days" } ?: "–",
                label = "longest without ⏳ in $monthName",
                note = monthRun?.let(::formatRun),
                modifier = Modifier.weight(1f),
            )
        }
        if (yearRun != null) {
            Text(
                text = "Longest in ${SheetConfig.FIRST_DAY.year}: ${yearRun.days} day${if (yearRun.days == 1) "" else "s"} " +
                    "without LNS (${formatRun(yearRun)})",
                style = MaterialTheme.typography.bodySmall,
                color = ink.copy(alpha = 0.88f),
            )
        }
    }
}

@Composable
private fun LnsFigure(value: String, label: String, note: String?, modifier: Modifier = Modifier) {
    val ink = Color.White
    Column(modifier.fillMaxHeight().clip(TILE_SHAPE).background(ink.copy(alpha = 0.13f)).padding(horizontal = 14.dp, vertical = 11.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = ink)
        Text(label, style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.88f))
        if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.75f), modifier = Modifier.padding(top = 3.dp))
    }
}

/** One month's chart. The number at the top is the average, or the bar you tap. */
@Composable
private fun ChartCard(
    emoji: String,
    title: String,
    points: List<ChartPoint>,
    month: YearMonth,
    color: Color,
    axisLabel: (Int) -> String = ::formatAxisClock,
    valueLabel: (Int) -> String = ::formatClock,
) {
    val average = remember(points) { points.averageMinutes() }
    var tapped by remember(points) { mutableStateOf<ChartPoint?>(null) }
    Section(
        emoji = emoji,
        title = title,
        trailing = {
            val shown = tapped
            if (average != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(valueLabel(shown?.minutes ?: average), style = MaterialTheme.typography.titleMedium)
                    Note(shown?.date?.format(TAPPED_DATE) ?: "average")
                }
            }
        },
    ) {
        TimeChart(points = points, month = month, color = color, average = average, selected = tapped, onSelect = { tapped = it }, axisLabel = axisLabel)
    }
}

private val TAPPED_DATE = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
