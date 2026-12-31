package com.example.helloworld

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.map

private val ENTRY_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val DAY_HEADING = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val FORM_DATE = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)

/** The Expenses tab: the month's entries, or its analytics. The add and edit form is [ExpenseEditor]. */
@Composable
fun ExpensesScreen(viewModel: ExpenseViewModel, view: ExpenseView) {
    val data = (viewModel.state as? ExpenseState.Ready)?.data
    val list = rememberLazyListState()
    // The button shrinks to its icon while you scroll down through the entries.
    val atTop by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }

    PageFrame(
        header = {
            PageHeader(
                title = if (view == ExpenseView.ANALYTICS) "Expense analytics" else "Expenses",
                actions = {
                    RefreshButton(viewModel.refreshing && data != null, viewModel::reload)
                    OthersButton()
                },
            ) {
                MonthStrip(viewModel.month, onSelect = { month -> if (month != null) viewModel.selectMonth(month) })
            }
        },
        floating = {
            if (data != null && view == ExpenseView.ENTRIES) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::startAdding,
                    expanded = atTop,
                    icon = { Icon(Icons.Default.Add, contentDescription = "Add entry") },
                    text = { Text("Add entry", style = MaterialTheme.typography.titleSmall) },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                )
            }
        },
    ) {
        when (val state = viewModel.state) {
            ExpenseState.Loading -> LoadingCards(heights = listOf(150.dp, 210.dp, 150.dp, 210.dp))
            is ExpenseState.Failed -> MessageCard(
                emoji = "⚠️",
                title = "Couldn't load expenses",
                body = state.message,
                actionLabel = "Try again",
                onAction = viewModel::reload,
            )
            is ExpenseState.Ready -> when (view) {
                ExpenseView.ENTRIES -> ExpenseEntries(
                    data = state.data,
                    month = viewModel.month,
                    error = viewModel.error,
                    list = list,
                    onEdit = viewModel::startEditing,
                )
                ExpenseView.ANALYTICS -> ExpenseAnalytics(
                    data = state.data,
                    month = viewModel.month,
                    includeFamily = viewModel.includeFamily,
                    wholeYear = viewModel.wholeYear,
                    error = viewModel.error,
                    onIncludeFamilyChange = viewModel::changeIncludeFamily,
                    onWholeYearChange = viewModel::changeWholeYear,
                )
            }
        }
    }
}

/** Says which sheet rows aren't listed because their date can't be read. */
internal fun unreadableRows(rows: List<Int>, tab: String): String {
    val which = if (rows.size == 1) "Row ${rows.single()}" else "Rows ${rows.take(5).joinToString(", ")}${if (rows.size > 5) " and ${rows.size - 5} more" else ""}"
    val verb = if (rows.size == 1) "has" else "have"
    return "$which of $tab $verb no date Lipin can read, so ${if (rows.size == 1) "it isn't" else "they aren't"} listed. Fix the date in the sheet."
}

/** One month's entries, worked out once per month rather than while you scroll. */
private class MonthEntries(data: ExpenseData, month: YearMonth) {
    private val entries = data.transactions.filter { YearMonth.from(it.date) == month }
        .sortedWith(compareByDescending<Transaction> { it.date }.thenByDescending { it.time?.toSecondOfDay() ?: -1 }.thenByDescending { it.row })
    val days: List<Day> = entries.groupBy { it.date }.map { (date, list) -> Day(date, list) }
    val income: Double = entries.filter { it.isIncome }.sumOf { it.amount }
    val expense: Double = entries.filter { it.countsAsExpense(includeFamily = false) }.sumOf { it.amount }
    val family: Double = entries.filter { !it.isIncome && it.family }.sumOf { it.amount }

    class Day(val date: LocalDate, val entries: List<Transaction>) {
        val spent: Double = entries.filter { !it.isIncome }.sumOf { it.amount }
    }
}

/** The chosen month's entries, newest day first, with the month's totals on top. */
@Composable
private fun ExpenseEntries(
    data: ExpenseData,
    month: YearMonth,
    error: String?,
    list: LazyListState,
    onEdit: (Transaction) -> Unit,
) {
    val entries = remember(data, month) { MonthEntries(data, month) }
    val monthName = month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    val palette = MaterialTheme.lipin.series
    // A new month starts at its top; coming back to the same one stays where you were.
    var shownMonth by rememberSaveable { mutableStateOf(month.toString()) }
    LaunchedEffect(month) {
        if (shownMonth != month.toString()) {
            shownMonth = month.toString()
            list.scrollToItem(0)
        }
    }

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 96.dp),
    ) {
        item(key = "totals") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (YearLock.isClosed(month.year)) LockedBanner(month.year)
                if (error != null) ErrorBanner(error)
                if (data.unreadable.isNotEmpty()) ErrorBanner(unreadableRows(data.unreadable, ExpenseConfig.tabName(month.year)))
                MonthTotals(monthName, entries.income, entries.expense, entries.family)
            }
        }
        if (entries.days.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = "No entries in $monthName yet. Tap Add entry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                )
            }
        }
        entries.days.forEach { day ->
            item(key = "day-${day.date}", contentType = "day") {
                Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = day.date.format(DAY_HEADING),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    if (day.spent > 0) Note("spent ${formatMoney(day.spent)}")
                }
            }
            itemsIndexed(day.entries, key = { _, t -> "row-${t.row}" }, contentType = { _, _ -> "entry" }) { i, entry ->
                TransactionRow(
                    t = entry,
                    color = colorFor(entry.category, data.categories, palette),
                    isFirst = i == 0,
                    isLast = i == day.entries.lastIndex,
                    onClick = { onEdit(entry) },
                )
            }
        }
    }
}

/** What the month came to: spent, income and family. */
@Composable
private fun MonthTotals(monthName: String, income: Double, expense: Double, family: Double) {
    Column(Modifier.fillMaxWidth().clip(CARD_SHAPE).background(HeroBrush).padding(20.dp)) {
        Text("Spent in $monthName", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
        Text(formatMoney(expense), style = MaterialTheme.typography.displaySmall, color = Color.White, maxLines = 1)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HeroFigure("Income", formatMoney(income), Modifier.weight(1f))
            HeroFigure("Family", formatMoney(family), Modifier.weight(1f))
        }
    }
}

@Composable
private fun HeroFigure(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(TILE_SHAPE).background(Color.White.copy(alpha = 0.13f)).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f))
        Text(value, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One entry. A day's entries share a card, so the first and last round its corners. */
@Composable
private fun TransactionRow(t: Transaction, color: Color, isFirst: Boolean, isLast: Boolean, onClick: () -> Unit) {
    val top = if (isFirst) 22.dp else 0.dp
    val bottom = if (isLast) 22.dp else 0.dp
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            if (!isFirst) RowDivider(Modifier.padding(start = 68.dp))
            Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(categoryEmoji(t.category), color.copy(alpha = 0.16f), size = 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = t.remarks.ifBlank { t.category },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            t.category.takeIf { t.remarks.isNotBlank() },
                            t.mode.trim().takeIf { it.isNotEmpty() },
                            t.time?.format(ENTRY_TIME),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (t.family || t.associate.isNotBlank()) {
                        Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (t.family) Tag("👪 Family")
                            if (t.associate.isNotBlank()) {
                                Tag("🤝 ${t.associate}" + (t.associatedAmount?.let { " · ${formatMoney(it)}" } ?: ""))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = (if (t.isIncome) "+" else "−") + formatMoney(t.amount),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (t.isIncome) MaterialTheme.lipin.income else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

/** The add / edit form, with every DE 2026 column except Balance. It slides over the pages. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditor(draft: ExpenseDraft, data: ExpenseData, viewModel: ExpenseViewModel, snackbar: SnackbarHostState) {
    var pickingDate by remember { mutableStateOf(false) }
    val isNew = draft.original == null
    val onChange = viewModel::updateDraft
    val quickRemarkActions = remember(viewModel) {
        QuickRemarkActions(
            add = viewModel::addQuickRemark,
            edit = viewModel::editQuickRemark,
            delete = viewModel::deleteQuickRemark,
            restore = viewModel::restoreQuickRemark,
        )
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        PageHeader(
            title = if (isNew) "New entry" else "Edit entry",
            leading = { HeaderButton(Icons.Default.Close, "Close without saving", viewModel::closeEditor, enabled = !viewModel.saving) },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SCREEN_SIDE, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppCard {
                Segmented(
                    options = listOf(false to "Expense", true to "Income"),
                    selected = draft.isIncome,
                    onSelect = { income -> onChange { it.copy(isIncome = income) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                AmountField(draft.amountText, draft.isIncome) { text -> onChange { it.copy(amountText = text) } }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DateField(draft.date, onClick = { pickingDate = true }, modifier = Modifier.weight(1f))
                    TimeField(
                        label = "Time",
                        time = draft.time,
                        onTimeChange = { t -> onChange { it.copy(time = t) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            AppCard {
                Note("Mode")
                ChipGroup(data.modes, draft.mode, { it.trim() }) { mode -> onChange { it.copy(mode = mode) } }
                RowDivider()
                Note("Category")
                ChipGroup(data.categories, draft.category, { "${categoryEmoji(it)} ${it.trim()}" }) { category -> onChange { it.copy(category = category) } }
            }

            SwitchRow(
                emoji = "👪",
                title = "Family (Fam.)",
                subtitle = "Left out of expense totals unless you include family",
                checked = draft.family,
                onCheckedChange = { checked -> onChange { it.copy(family = checked) } },
            )

            AppCard {
                LabelledTextField(
                    label = "Remarks",
                    value = draft.remarks,
                    onValueChange = { text -> onChange { it.copy(remarks = text) } },
                    placeholder = "For example: Bike stand",
                    minLines = 2,
                )
                // Tap a quick action to fill Remarks with it; you can still edit the text after.
                QuickRemarksSection(
                    items = viewModel.quickRemarks,
                    remarks = draft.remarks,
                    snackbar = snackbar,
                    onPick = { text -> onChange { it.copy(remarks = text) } },
                    actions = quickRemarkActions,
                )
            }

            Section("🤝", "Associates", trailing = { Note("Optional") }) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabelledTextField(
                        label = "Person",
                        value = draft.associate,
                        onValueChange = { text -> onChange { it.copy(associate = text) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.weight(1.2f),
                    )
                    LabelledTextField(
                        label = "Amount",
                        value = draft.associatedAmountText,
                        onValueChange = { text -> onChange { it.copy(associatedAmountText = text) } },
                        prefix = "₹ ",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Box(Modifier.navigationBarsPadding().padding(horizontal = SCREEN_SIDE, vertical = 10.dp)) {
            SaveButton(viewModel.saving, if (isNew) "Save entry" else "Save changes", viewModel::saveDraft)
        }
    }

    if (pickingDate) {
        CalendarDialog(
            current = draft.date,
            onDismiss = { pickingDate = false },
            onPick = { picked ->
                pickingDate = false
                onChange { it.copy(date = picked) }
            },
            confirmLabel = "OK",
            // Only days that can still be changed: this year's, or just today once the year is locked.
            // An entry that's in the sheet is one of those, so it stays in its year's tab.
            days = YearLock.openDays(),
        )
    }
}

/** The amount, large, in the colour of what it is. */
@Composable
private fun AmountField(text: String, isIncome: Boolean, onChange: (String) -> Unit) {
    val lipin = MaterialTheme.lipin
    val color by animateColorAsState(if (isIncome) lipin.income else lipin.expense, label = "amount")
    val style = MaterialTheme.typography.displaySmall.copy(color = color)
    val label = if (isIncome) "Income amount" else "Expense amount"
    AppTextField(
        value = text,
        onValueChange = onChange,
        placeholder = null,
        prefix = "₹ ",
        singleLine = true,
        textStyle = style,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        label = label,
    )
}

/** The entry's date, looking like the time next to it. */
@Composable
private fun DateField(date: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = TILE_SHAPE,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.heightIn(min = 62.dp).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Date", style = MaterialTheme.typography.labelMedium, modifier = Modifier.alpha(0.8f))
            Text(date.format(FORM_DATE), style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.heightIn(min = 25.dp).wrapContentHeight())
        }
    }
}

/** One choice out of [options], plus what's already chosen if the sheet's list no longer has it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(options: List<String>, chosen: String, label: (String) -> String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (options + listOfNotNull(chosen.takeIf { it.isNotBlank() && it !in options })).forEach { option ->
            AppChip(label(option), selected = option == chosen, onClick = { onPick(option) })
        }
    }
}
