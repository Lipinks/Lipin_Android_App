package com.example.helloworld

import androidx.compose.foundation.Canvas
import java.time.format.DateTimeFormatter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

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
        val months = all.map { YearMonth.from(it.date) }
        val first = months.minOrNull() ?: return@run emptyList()
        val last = months.max()
        generateSequence(first) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(last) }
            .map { m ->
                val inM = all.filter { YearMonth.from(it.date) == m }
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
    val sides = Modifier.padding(horizontal = 16.dp)
    var series by remember { mutableStateOf(MonthlySeries.EXPENSE) }
    // The category opened in "Where it went" and the mode opened in "How you paid", to list their
    // expenses. They stay open across months.
    var openCategory by remember { mutableStateOf<String?>(null) }
    var openMode by remember { mutableStateOf<String?>(null) }
    // Swiping sideways on a monthly card shows the month before or after. The breakdowns only
    // follow the month when they're showing one month.
    val swipeMonth = sides.swipeMonths(month, onMonthSelected)
    val swipeBreakdown = sides.swipeMonths(month, onMonthSelected, enabled = !wholeYear)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { MonthPicker(selected = month, onSelect = onMonthSelected) }
        if (error != null) item { ErrorBanner(error, sides) }

        // Like the "Add Family" box in your sheet.
        item {
            Surface(
                checked = includeFamily,
                onCheckedChange = onIncludeFamilyChange,
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                modifier = sides.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("👪", fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Include family expenses", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Entries ticked Fam. in the sheet",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = includeFamily, onCheckedChange = null)
                }
            }
        }

        item {
            AnalyticsCard("🗓️", "$monthName at a glance", swipeMonth) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MoneyTile("Income", stats.monthIncome, INCOME_GREEN, Modifier.weight(1f))
                    MoneyTile("Expense", stats.monthExpense, EXPENSE_RED, Modifier.weight(1f))
                    val saved = stats.monthIncome - stats.monthExpense
                    MoneyTile(if (saved >= 0) "Saved" else "Overspent", kotlin.math.abs(saved), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                }
                Text(
                    text = "2026 so far: income ${formatMoney(stats.yearIncome)} · expense ${formatMoney(stats.yearExpense)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            AnalyticsCard("📈", "Month by month", swipeMonth) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = series == MonthlySeries.EXPENSE,
                        onClick = { series = MonthlySeries.EXPENSE },
                        label = { Text("Expense") },
                    )
                    FilterChip(
                        selected = series == MonthlySeries.INCOME,
                        onClick = { series = MonthlySeries.INCOME },
                        label = { Text("Income") },
                    )
                }
                MonthlyBars(
                    months = stats.monthly,
                    value = { if (series == MonthlySeries.EXPENSE) it.expense else it.income },
                    color = if (series == MonthlySeries.EXPENSE) EXPENSE_RED else INCOME_GREEN,
                    selected = month,
                )
            }
        }

        // Month or whole-year switch for the two breakdowns below.
        item {
            Row(sides, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Breakdown for", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilterChip(selected = !wholeYear, onClick = { onWholeYearChange(false) }, label = { Text(monthName) })
                FilterChip(selected = wholeYear, onClick = { onWholeYearChange(true) }, label = { Text("All 2026") })
            }
        }

        item {
            AnalyticsCard("🍩", "Where it went · $scopeName", swipeBreakdown) {
                if (stats.byCategory.isEmpty()) {
                    EmptyNote("No expenses for $scopeName.")
                } else {
                    val colors = stats.byCategory.map { colorFor(it.name, data.categories) }
                    val open = stats.byCategory.firstOrNull { it.name == openCategory }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        // The open category stays bright; the rest fade.
                        Doughnut(
                            shares = stats.byCategory,
                            colors = stats.byCategory.mapIndexed { i, share ->
                                if (open == null || share == open) colors[i] else colors[i].copy(alpha = 0.25f)
                            },
                            modifier = Modifier.size(200.dp),
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(formatMoney(open?.amount ?: stats.scopeTotal), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                text = open?.name ?: "spent",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(120.dp),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (open == null) {
                        Text(
                            text = "Tap a category to see its expenses",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                    stats.byCategory.forEachIndexed { i, share ->
                        val isOpen = share == open
                        Column {
                            LegendRow(
                                color = colors[i],
                                label = "${categoryEmoji(share.name)}  ${share.name}",
                                amount = share.amount,
                                percent = share.amount / stats.scopeTotal,
                                open = isOpen,
                                onClick = { openCategory = if (isOpen) null else share.name },
                            )
                            if (isOpen) {
                                ExpenseList(stats.entriesIn(share.name), colors[i]) { it.mode.trim() }
                            }
                        }
                    }
                }
            }
        }

        item {
            AnalyticsCard("💳", "How you paid · $scopeName", swipeBreakdown) {
                if (stats.byMode.isEmpty()) {
                    EmptyNote("No expenses for $scopeName.")
                } else {
                    val largest = stats.byMode.first().amount
                    if (stats.byMode.none { it.name == openMode }) {
                        Text(
                            text = "Tap a mode to see its expenses",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    stats.byMode.forEach { share ->
                        val isOpen = share.name == openMode
                        val color = colorFor(share.name, data.modes)
                        Column {
                            ShareBar(share, largest, color, open = isOpen, onClick = { openMode = if (isOpen) null else share.name })
                            if (isOpen) {
                                ExpenseList(stats.entriesPaidWith(share.name), color) { "${categoryEmoji(it.category)} ${it.category.trim()}" }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AnalyticsCard(
    emoji: String,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emoji, fontSize = 18.sp)
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One bar per month with its amount on top; the chosen month is drawn solid, the rest lighter. */
@Composable
private fun MonthlyBars(
    months: List<MonthMoney>,
    value: (MonthMoney) -> Double,
    color: Color,
    selected: YearMonth,
) {
    if (months.isEmpty()) {
        EmptyNote("No entries yet.")
        return
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val valueStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
    val baseColor = MaterialTheme.colorScheme.outlineVariant
    val values = months.map(value)
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1.0)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
    ) {
        val top = 18.dp.toPx()
        val bottom = 20.dp.toPx()
        val chartHeight = size.height - top - bottom
        val slot = size.width / months.size
        val barWidth = (slot * 0.6f).coerceAtMost(36.dp.toPx())
        drawLine(baseColor, Offset(0f, top + chartHeight), Offset(size.width, top + chartHeight), strokeWidth = 1.dp.toPx())
        months.forEachIndexed { i, m ->
            val centerX = slot * (i + 0.5f)
            val barHeight = (values[i] / max).toFloat() * chartHeight
            val isSelected = m.month == selected
            drawRoundRect(
                color = if (isSelected) color else color.copy(alpha = 0.4f),
                topLeft = Offset(centerX - barWidth / 2f, top + chartHeight - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            )
            if (values[i] > 0) {
                val amount = measurer.measure(formatMoneyShort(values[i]), valueStyle)
                drawText(amount, topLeft = Offset(centerX - amount.size.width / 2f, top + chartHeight - barHeight - amount.size.height - 2.dp.toPx()))
            }
            val label = measurer.measure(m.month.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), labelStyle)
            drawText(label, topLeft = Offset(centerX - label.size.width / 2f, size.height - label.size.height))
        }
    }
}

/** A ring split into coloured slices, largest first. */
@Composable
private fun Doughnut(shares: List<Share>, colors: List<Color>, modifier: Modifier = Modifier) {
    val total = shares.sumOf { it.amount }.takeIf { it > 0 } ?: return
    Canvas(modifier) {
        val thickness = 30.dp.toPx()
        val diameter = size.minDimension - thickness
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val gap = if (shares.size > 1) 1.5f else 0f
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

@Composable
private fun LegendRow(color: Color, label: String, amount: Double, percent: Double, open: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (open) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClickLabel = if (open) "Hide expenses" else "Show expenses", onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(formatMoney(amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(
            text = "${(percent * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(start = 8.dp)
                .width(36.dp),
        )
        Icon(
            imageVector = if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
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
            .padding(start = 11.dp, top = 4.dp, bottom = 4.dp)
            .drawBehind { drawRect(color, size = Size(2.dp.toPx(), size.height)) }
            .padding(start = 14.dp, end = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = if (entries.size == 1) "1 expense" else "${entries.size} expenses",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        entries.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t.remarks.ifBlank { t.category.trim() },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            t.date.format(ENTRY_DAY),
                            t.time?.format(ENTRY_CLOCK),
                            detail(t).trim().takeIf { it.isNotEmpty() },
                            "Fam.".takeIf { t.family },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(formatMoney(t.amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** A labelled horizontal bar, sized against the largest share. */
@Composable
private fun ShareBar(share: Share, largest: Double, color: Color, open: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (open) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable(onClickLabel = if (open) "Hide expenses" else "Show expenses", onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(share.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(formatMoney(share.amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Icon(
                imageVector = if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp).size(18.dp),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth((share.amount / largest).toFloat().coerceIn(0.02f, 1f))
                    .height(10.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}
