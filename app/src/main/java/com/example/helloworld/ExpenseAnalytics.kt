package com.example.helloworld

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map

/** One month's money. */
data class MonthMoney(val month: YearMonth, val income: Double, val expense: Double)

/** One slice of a breakdown: a category or a payment mode and how much went there. */
data class Share(val name: String, val amount: Double)

/**
 * The numbers behind your Analytics 2026 tab. Like the sheet, family expenses ("Fam.") are
 * left out of expense totals unless [includeFamily] is on; income always counts.
 */
class ExpenseStats(data: ExpenseData, val month: YearMonth, includeFamily: Boolean, wholeYear: Boolean) {
    private val all = data.transactions

    private fun inMonth(t: Transaction) = YearMonth.from(t.date) == month

    val monthIncome: Double = all.filter { it.isIncome && inMonth(it) }.sumOf { it.amount }
    val monthExpense: Double = all.filter { it.countsAsExpense(includeFamily) && inMonth(it) }.sumOf { it.amount }
    val yearIncome: Double = all.filter { it.isIncome }.sumOf { it.amount }
    val yearExpense: Double = all.filter { it.countsAsExpense(includeFamily) }.sumOf { it.amount }

    /** Every month from your first entry to your last. */
    val monthly: List<MonthMoney> = run {
        val byMonth = all.groupBy { YearMonth.from(it.date) }
        val first = byMonth.keys.minOrNull() ?: return@run emptyList()
        val last = byMonth.keys.max()
        generateSequence(first) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(last) }
            .map { m ->
                val inM = byMonth[m].orEmpty()
                MonthMoney(
                    month = m,
                    income = inM.filter { it.isIncome }.sumOf { it.amount },
                    expense = inM.filter { it.countsAsExpense(includeFamily) }.sumOf { it.amount },
                )
            }
            .toList()
    }

    private val scoped = all.filter { it.countsAsExpense(includeFamily) && (wholeYear || inMonth(it)) }
    val scopeTotal: Double = scoped.sumOf { it.amount }
    val byCategory: List<Share> = shares(scoped) { it.category }
    val byMode: List<Share> = shares(scoped) { it.mode }

    /** The expenses behind one [byCategory] slice, newest first. */
    fun entriesIn(category: String): List<Transaction> = newestFirst(scoped.filter { groupName(it.category) == category })

    /** The expenses behind one [byMode] bar, newest first. */
    fun entriesPaidWith(mode: String): List<Transaction> = newestFirst(scoped.filter { groupName(it.mode) == mode })

    private fun newestFirst(items: List<Transaction>) =
        items.sortedWith(compareByDescending<Transaction> { it.date }.thenByDescending { it.time })

    private fun groupName(name: String) = name.trim().ifEmpty { "Other" }

    private fun shares(items: List<Transaction>, key: (Transaction) -> String): List<Share> =
        items.groupBy { groupName(key(it)) }
            .map { (name, group) -> Share(name, group.sumOf { it.amount }) }
            .filter { it.amount > 0 }
            .sortedByDescending { it.amount }
}

private enum class MonthlySeries { EXPENSE, INCOME }

@Composable
fun ExpenseAnalytics(
    data: ExpenseData,
    month: YearMonth,
    includeFamily: Boolean,
    wholeYear: Boolean,
    error: String?,
    onMonthSelected: (YearMonth) -> Unit,
    onIncludeFamilyChange: (Boolean) -> Unit,
    onWholeYearChange: (Boolean) -> Unit,
) {
    val stats = remember(data, month, includeFamily, wholeYear) { ExpenseStats(data, month, includeFamily, wholeYear) }
    val monthName = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    val scopeName = if (wholeYear) "2026" else monthName
    val lipin = MaterialTheme.lipin
    var series by rememberSaveable { mutableStateOf(MonthlySeries.EXPENSE) }
    // The category opened in "Where it went" and the mode opened in "How you paid", to list their
    // expenses. They stay open across months.
    var openCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var openMode by rememberSaveable { mutableStateOf<String?>(null) }
    // Swiping sideways on a monthly card shows the month before or after. The breakdowns only
    // follow the month when they're showing one month.
    val swipeMonth = Modifier.swipeMonths(month, onMonthSelected)
    val swipeBreakdown = Modifier.swipeMonths(month, onMonthSelected, enabled = !wholeYear)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (error != null) item(key = "error") { ErrorBanner(error) }

        item(key = "glance") {
            Section("🗓️", "$monthName at a glance", swipeMonth) {
                val saved = stats.monthIncome - stats.monthExpense
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat(formatMoney(stats.monthIncome), "Income", Modifier.weight(1f), valueColor = lipin.income)
                    Stat(formatMoney(stats.monthExpense), "Expense", Modifier.weight(1f), valueColor = lipin.expense)
                    Stat(formatMoney(abs(saved)), if (saved >= 0) "Saved" else "Overspent", Modifier.weight(1f))
                }
                // How much of the income is spent.
                if (stats.monthIncome > 0) {
                    ShareLine((stats.monthExpense / stats.monthIncome).toFloat(), lipin.expense)
                }
                Note("2026 so far: income ${formatMoney(stats.yearIncome)} · expense ${formatMoney(stats.yearExpense)}")
            }
        }

        // Like the "Add Family" box in your sheet.
        item(key = "family") {
            SwitchRow("👪", "Include family expenses", "Entries ticked Fam. in the sheet", includeFamily, onIncludeFamilyChange)
        }

        item(key = "months") {
            Section("📈", "Month by month", swipeMonth) {
                Segmented(
                    options = listOf(MonthlySeries.EXPENSE to "Expense", MonthlySeries.INCOME to "Income"),
                    selected = series,
                    onSelect = { series = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                MonthlyBars(
                    months = stats.monthly,
                    value = { if (series == MonthlySeries.EXPENSE) it.expense else it.income },
                    color = if (series == MonthlySeries.EXPENSE) lipin.expense else lipin.income,
                    selected = month,
                )
            }
        }

        // Month or whole-year switch for the two breakdowns below.
        item(key = "scope") {
            Row(Modifier.padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Breakdown for", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Segmented(
                    options = listOf(false to monthName, true to "All 2026"),
                    selected = wholeYear,
                    onSelect = onWholeYearChange,
                    modifier = Modifier.width(210.dp),
                )
            }
        }

        item(key = "categories") {
            Section("🍩", "Where it went · $scopeName", swipeBreakdown) {
                if (stats.byCategory.isEmpty()) {
                    Note("No expenses for $scopeName.")
                } else {
                    val colors = stats.byCategory.map { colorFor(it.name, data.categories, lipin.series) }
                    val open = stats.byCategory.firstOrNull { it.name == openCategory }
                    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                        // The open category stays bright; the rest fade.
                        Doughnut(
                            shares = stats.byCategory,
                            colors = stats.byCategory.mapIndexed { i, share ->
                                if (open == null || share == open) colors[i] else colors[i].copy(alpha = 0.22f)
                            },
                            modifier = Modifier.size(188.dp),
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(formatMoney(open?.amount ?: stats.scopeTotal), style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = open?.name ?: "spent",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(116.dp),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (open == null) {
                        Note("Tap a category to see its expenses", Modifier.fillMaxWidth().wrapContentWidth())
                    }
                    val largest = stats.byCategory.first().amount
                    Column(Modifier.reachSides(8.dp)) {
                        stats.byCategory.forEachIndexed { i, share ->
                            key(share.name) {
                                val isOpen = share == open
                                BreakdownRow(
                                    emoji = categoryEmoji(share.name),
                                    name = share.name,
                                    amount = share.amount,
                                    percent = share.amount / stats.scopeTotal,
                                    bar = (share.amount / largest).toFloat(),
                                    color = colors[i],
                                    open = isOpen,
                                    onClick = { openCategory = if (isOpen) null else share.name },
                                ) {
                                    ExpenseList(remember(stats, share) { stats.entriesIn(share.name) }, colors[i]) { it.mode.trim() }
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "modes") {
            Section("💳", "How you paid · $scopeName", swipeBreakdown) {
                if (stats.byMode.isEmpty()) {
                    Note("No expenses for $scopeName.")
                } else {
                    val largest = stats.byMode.first().amount
                    if (stats.byMode.none { it.name == openMode }) Note("Tap a mode to see its expenses")
                    Column(Modifier.reachSides(8.dp)) {
                        stats.byMode.forEach { share ->
                            key(share.name) {
                                val isOpen = share.name == openMode
                                val color = colorFor(share.name, data.modes, lipin.series)
                                BreakdownRow(
                                    emoji = null,
                                    name = share.name,
                                    amount = share.amount,
                                    percent = share.amount / stats.scopeTotal,
                                    bar = (share.amount / largest).toFloat(),
                                    color = color,
                                    open = isOpen,
                                    onClick = { openMode = if (isOpen) null else share.name },
                                ) {
                                    ExpenseList(remember(stats, share) { stats.entriesPaidWith(share.name) }, color) {
                                        "${categoryEmoji(it.category)} ${it.category.trim()}"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One bar per month, the chosen month solid and the rest lighter, each with its amount in
 * thousands. Labels never touch: when they don't all fit, only the chosen month keeps its amount,
 * and the months shrink to their first letters.
 */
@Composable
private fun MonthlyBars(
    months: List<MonthMoney>,
    value: (MonthMoney) -> Double,
    color: Color,
    selected: YearMonth,
) {
    if (months.isEmpty()) {
        Note("No entries yet.")
        return
    }
    val measurer = rememberTextMeasurer()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = quiet)
    val chosenStyle = MaterialTheme.typography.labelSmall.copy(color = strong, fontWeight = FontWeight.Bold)
    val baseColor = MaterialTheme.colorScheme.outlineVariant
    val values = months.map(value)
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1.0)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp),
    ) {
        val top = 18.dp.toPx()
        val bottom = 22.dp.toPx()
        val chartHeight = size.height - top - bottom
        val slot = size.width / months.size
        val barWidth = (slot * 0.62f).coerceAtMost(34.dp.toPx())
        val corner = CornerRadius(5.dp.toPx())
        val space = 2.dp.toPx()
        fun name(m: MonthMoney, style: TextStyle) = m.month.month.getDisplayName(style, Locale.ENGLISH)
        val nameStyle = if (months.all { measurer.measure(name(it, TextStyle.SHORT), chosenStyle).size.width + space <= slot }) TextStyle.SHORT else TextStyle.NARROW
        val amounts = values.map { measurer.measure(barLabel(it), labelStyle) }
        val showAll = amounts.all { it.size.width + space <= slot }
        /** How far bar [i] or its amount reaches sideways from its centre. */
        fun reach(i: Int) = if (i !in months.indices) slot / 2f else maxOf(barWidth, if (showAll) amounts[i].size.width.toFloat() else 0f) / 2f + space
        months.forEachIndexed { i, m ->
            val centerX = slot * (i + 0.5f)
            val barHeight = (values[i] / max).toFloat() * chartHeight
            val isSelected = m.month == selected
            // Rounded at the top, flat on the line.
            val bar = Path().apply {
                addRoundRect(
                    RoundRect(
                        Rect(Offset(centerX - barWidth / 2f, top + chartHeight - barHeight), Size(barWidth, barHeight)),
                        topLeft = corner, topRight = corner,
                    )
                )
            }
            drawPath(bar, if (isSelected) color else color.copy(alpha = 0.32f))
            if (values[i] > 0 && (isSelected || showAll)) {
                // The chosen month says as much as fits between its neighbours, or the card's edges.
                val from = centerX - slot + reach(i - 1)
                val to = centerX + slot - reach(i + 1)
                val amount = if (!isSelected) amounts[i] else {
                    val exact = formatMoneyShort(values[i])
                    val choices = listOf(exact, exact.removePrefix("₹"), barLabel(values[i])).map { measurer.measure(it, chosenStyle) }
                    choices.firstOrNull { it.size.width <= to - from } ?: choices.last()
                }
                val width = amount.size.width
                val x = (centerX - width / 2f).coerceAtMost(to - width).coerceAtLeast(from).coerceIn(0f, size.width - width)
                drawText(amount, topLeft = Offset(x, top + chartHeight - barHeight - amount.size.height - space))
            }
            val label = measurer.measure(name(m, nameStyle), if (isSelected) chosenStyle else labelStyle)
            drawText(label, topLeft = Offset(centerX - label.size.width / 2f, size.height - label.size.height))
        }
        drawLine(baseColor, Offset(0f, top + chartHeight), Offset(size.width, top + chartHeight), strokeWidth = 1.dp.toPx())
    }
}

/** The shortest an amount can be said over a bar: 850, 48k, 1.2L. */
private fun barLabel(amount: Double): String = when {
    amount < 1_000 -> "${amount.roundToInt()}"
    amount < 99_500 -> "${(amount / 1_000).roundToInt()}k"
    else -> formatMoneyShort(amount).removePrefix("₹")
}

/** A ring split into coloured slices, largest first. */
@Composable
private fun Doughnut(shares: List<Share>, colors: List<Color>, modifier: Modifier = Modifier) {
    val total = shares.sumOf { it.amount }.takeIf { it > 0 } ?: return
    Canvas(modifier) {
        val thickness = 22.dp.toPx()
        val diameter = size.minDimension - thickness
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        // About 2dp between slices.
        val gap = if (shares.size > 1) (2.dp.toPx() / (diameter * Math.PI.toFloat()) * 360f) else 0f
        var start = -90f
        shares.forEachIndexed { i, share ->
            val sweep = (share.amount / total * 360f).toFloat()
            drawArc(
                color = colors[i],
                startAngle = start + gap / 2f,
                sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                useCenter = false,
                topLeft = topLeft,
                size = Size(diameter, diameter),
                style = Stroke(width = thickness),
            )
            start += sweep
        }
    }
}

/** One line of a breakdown: its name, amount and share, with a bar. Tapping it opens [details]. */
@Composable
private fun BreakdownRow(
    emoji: String?,
    name: String,
    amount: Double,
    percent: Double,
    bar: Float,
    color: Color,
    open: Boolean,
    onClick: () -> Unit,
    details: @Composable () -> Unit,
) {
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "arrow")
    val back by animateColorAsState(if (open) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface, label = "row")
    Column(Modifier.clip(TILE_SHAPE).background(back)) {
        Row(
            modifier = Modifier
                .clickable(onClickLabel = if (open) "Hide expenses" else "Show expenses", onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (emoji != null) {
                EmojiBadge(emoji, color.copy(alpha = 0.16f))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(formatMoney(amount), style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (percent < 0.01) "<1%" else "${(percent * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(38.dp),
                    )
                }
                ShareLine(bar, color, height = 5.dp)
            }
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp).size(18.dp).rotate(turn),
            )
        }
        AnimatedVisibility(visible = open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { details() }
    }
}

private val ENTRY_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val ENTRY_CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

/**
 * The expenses behind an opened category or mode, newest first, with a line in its colour.
 * [detail] is the extra fact for each line: the mode under a category, the category under a mode.
 */
@Composable
private fun ExpenseList(entries: List<Transaction>, color: Color, detail: (Transaction) -> String) {
    Column(
        modifier = Modifier
            .padding(start = 24.dp, top = 2.dp, bottom = 12.dp, end = 12.dp)
            .drawBehind { drawRoundRect(color, size = Size(2.dp.toPx(), size.height), cornerRadius = CornerRadius(1.dp.toPx())) }
            .padding(start = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Note(if (entries.size == 1) "1 expense" else "${entries.size} expenses")
        entries.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t.remarks.ifBlank { t.category.trim() },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Note(
                        listOfNotNull(
                            t.date.format(ENTRY_DAY),
                            t.time?.format(ENTRY_CLOCK),
                            detail(t).trim().takeIf { it.isNotEmpty() },
                            "Fam.".takeIf { t.family },
                        ).joinToString(" · ")
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(formatMoney(t.amount), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
