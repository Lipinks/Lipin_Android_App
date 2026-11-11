package com.example.helloworld

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ENTRY_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val DAY_HEADING = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val FORM_DATE = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)

/** The Expenses tab: your entries (add and edit) and their analytics. */
@Composable
fun ExpensesScreen(viewModel: ExpenseViewModel) {
    // One snackbar for both the list and the form, so "Added ✓" isn't lost when the form closes.
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    val data = (viewModel.state as? ExpenseState.Ready)?.data
    val draft = viewModel.draft
    if (draft != null && data != null) {
        BackHandler { viewModel.closeEditor() }
        ExpenseEditor(
            draft = draft,
            modes = data.modes,
            categories = data.categories,
            saving = viewModel.saving,
            snackbar = snackbar,
            quickRemarks = viewModel.quickRemarks,
            quickRemarkActions = remember(viewModel) {
                QuickRemarkActions(
                    add = viewModel::addQuickRemark,
                    edit = viewModel::editQuickRemark,
                    delete = viewModel::deleteQuickRemark,
                    restore = viewModel::restoreQuickRemark,
                )
            },
            onChange = viewModel::updateDraft,
            onSave = viewModel::saveDraft,
            onClose = viewModel::closeEditor,
        )
        return
    }

    Scaffold(
        topBar = {
            ExpenseHeader(
                view = viewModel.view,
                refreshing = viewModel.refreshing,
                onViewChange = viewModel::selectView,
                onRefresh = viewModel::reload,
            )
        },
        floatingActionButton = {
            if (data != null && viewModel.view == ExpenseView.ENTRIES) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::startAdding,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Add entry") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val state = viewModel.state) {
                ExpenseState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is ExpenseState.Failed -> MessageCard(
                    emoji = "⚠️",
                    title = "Couldn't load expenses",
                    body = state.message,
                    actionLabel = "Try again",
                    onAction = viewModel::reload,
                    modifier = Modifier.align(Alignment.Center),
                )
                is ExpenseState.Ready -> when (viewModel.view) {
                    ExpenseView.ENTRIES -> ExpenseEntries(
                        data = state.data,
                        month = viewModel.month,
                        error = viewModel.error,
                        onMonthSelected = viewModel::selectMonth,
                        onEdit = viewModel::startEditing,
                    )
                    ExpenseView.ANALYTICS -> ExpenseAnalytics(
                        data = state.data,
                        month = viewModel.month,
                        includeFamily = viewModel.includeFamily,
                        wholeYear = viewModel.wholeYear,
                        error = viewModel.error,
                        onMonthSelected = viewModel::selectMonth,
                        onIncludeFamilyChange = viewModel::changeIncludeFamily,
                        onWholeYearChange = viewModel::changeWholeYear,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpenseHeader(
    view: ExpenseView,
    refreshing: Boolean,
    onViewChange: (ExpenseView) -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(HeaderGradient))
            .statusBarsPadding()
            .padding(start = 24.dp, end = 8.dp, top = 16.dp, bottom = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Expenses",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "From your ${ExpenseConfig.TAB_NAME} tab",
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
        Spacer(Modifier.height(12.dp))
        HeaderSwitch(
            options = listOf(ExpenseView.ENTRIES to "📒  Entries", ExpenseView.ANALYTICS to "📊  Analytics"),
            selected = view,
            onSelect = onViewChange,
            modifier = Modifier.padding(end = 16.dp).fillMaxWidth(),
        )
    }
}

/** A two-way pill switch for the coloured headers, like Entries | Analytics. */
@Composable
internal fun <T> HeaderSwitch(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.15f))
            .padding(4.dp),
    ) {
        options.forEach { (option, label) ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (isSelected) Color.White else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) HeaderGradient.first() else Color.White,
                )
            }
        }
    }
}

/** The chosen month's entries, newest day first, with the month's totals on top. */
@Composable
private fun ExpenseEntries(
    data: ExpenseData,
    month: YearMonth,
    error: String?,
    onMonthSelected: (YearMonth) -> Unit,
    onEdit: (Transaction) -> Unit,
) {
    val entries = remember(data, month) {
        data.transactions.filter { YearMonth.from(it.date) == month }
            .sortedWith(compareByDescending<Transaction> { it.date.toEpochDay() }.thenByDescending { it.time?.toSecondOfDay() ?: -1 }.thenByDescending { it.row })
    }
    val days = remember(entries) { entries.groupBy { it.date }.toList() }
    val sides = Modifier.padding(horizontal = 16.dp)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { MonthPicker(selected = month, onSelect = onMonthSelected) }
        if (error != null) {
            item { ErrorBanner(error, sides) }
        }
        item {
            MonthTotals(
                income = entries.filter { it.isIncome }.sumOf { it.amount },
                expense = entries.filter { it.countsAsExpense(includeFamily = false) }.sumOf { it.amount },
                family = entries.filter { !it.isIncome && it.family }.sumOf { it.amount },
                modifier = sides.padding(top = 8.dp, bottom = 8.dp),
            )
        }
        if (entries.isEmpty()) {
            item {
                Text(
                    text = "No entries in ${month.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)} yet. Tap Add entry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = sides.padding(vertical = 24.dp),
                )
            }
        }
        days.forEach { (date, dayEntries) ->
            item(key = "day-$date") {
                Row(sides.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = date.format(DAY_HEADING),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    val spent = dayEntries.filter { !it.isIncome }.sumOf { it.amount }
                    if (spent > 0) {
                        Text(
                            text = "spent ${formatMoney(spent)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(dayEntries, key = { "row-${it.row}" }) { entry ->
                TransactionRow(entry, colorFor(entry.category, data.categories), onClick = { onEdit(entry) }, modifier = sides)
            }
        }
    }
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Text("Couldn't refresh, showing earlier data. $message", modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun MonthTotals(income: Double, expense: Double, family: Double, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MoneyTile("Income", income, INCOME_GREEN, Modifier.weight(1f))
        MoneyTile("Expense", expense, EXPENSE_RED, Modifier.weight(1f))
        MoneyTile("Family", family, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
    }
}

@Composable
fun MoneyTile(label: String, amount: Double, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = formatMoney(amount),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TransactionRow(t: Transaction, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(categoryEmoji(t.category), fontSize = 20.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = t.remarks.ifBlank { t.category },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(
                        t.category.takeIf { t.remarks.isNotBlank() },
                        t.mode.trim().takeIf { it.isNotEmpty() },
                        t.time?.format(ENTRY_TIME),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (t.family || t.associate.isNotBlank()) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (t.family) Tag("👪 Family")
                        if (t.associate.isNotBlank()) {
                            Tag("🤝 ${t.associate}" + (t.associatedAmount?.let { " · ${formatMoney(it)}" } ?: ""))
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = (if (t.isIncome) "+" else "−") + formatMoney(t.amount),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (t.isIncome) INCOME_GREEN else MaterialTheme.colorScheme.onSurface,
            )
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

/** The add / edit form, with every DE 2026 column except Balance. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpenseEditor(
    draft: ExpenseDraft,
    modes: List<String>,
    categories: List<String>,
    saving: Boolean,
    snackbar: SnackbarHostState,
    quickRemarks: List<String>?,
    quickRemarkActions: QuickRemarkActions,
    onChange: ((ExpenseDraft) -> ExpenseDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    var pickingDate by remember { mutableStateOf(false) }
    val isNew = draft.original == null

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(HeaderGradient))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, enabled = !saving) {
                    Icon(Icons.Default.Close, contentDescription = "Close without saving", tint = Color.White)
                }
                Text(
                    text = if (isNew) "New entry" else "Edit entry",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
        },
        bottomBar = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(16.dp),
            ) {
                Button(
                    onClick = onSave,
                    enabled = !saving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Text(if (isNew) "Save entry" else "Save changes", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Expense / Income
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TypeTile("💸", "Expense", selected = !draft.isIncome, color = EXPENSE_RED, modifier = Modifier.weight(1f)) {
                    onChange { it.copy(isIncome = false) }
                }
                TypeTile("💰", "Income", selected = draft.isIncome, color = INCOME_GREEN, modifier = Modifier.weight(1f)) {
                    onChange { it.copy(isIncome = true) }
                }
            }

            OutlinedTextField(
                value = draft.amountText,
                onValueChange = { text -> onChange { it.copy(amountText = text) } },
                label = { Text(if (draft.isIncome) "Income amount" else "Expense amount") },
                prefix = { Text("₹ ") },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    onClick = { pickingDate = true },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("Date", style = MaterialTheme.typography.labelMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = draft.date.format(FORM_DATE),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                TimeField(
                    label = "Time",
                    time = draft.time,
                    onTimeChange = { t -> onChange { it.copy(time = t) } },
                    modifier = Modifier.weight(1f),
                )
            }

            FieldGroup("Mode") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (modes + listOfNotNull(draft.mode.takeIf { it.isNotBlank() && it !in modes })).forEach { mode ->
                        FilterChip(
                            selected = mode == draft.mode,
                            onClick = { onChange { it.copy(mode = mode) } },
                            label = { Text(mode.trim()) },
                        )
                    }
                }
            }

            FieldGroup("Category") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (categories + listOfNotNull(draft.category.takeIf { it.isNotBlank() && it !in categories })).forEach { category ->
                        FilterChip(
                            selected = category == draft.category,
                            onClick = { onChange { it.copy(category = category) } },
                            label = { Text("${categoryEmoji(category)} ${category.trim()}") },
                        )
                    }
                }
            }

            Surface(
                checked = draft.family,
                onCheckedChange = { checked -> onChange { it.copy(family = checked) } },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("👪", fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Family (Fam.)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Left out of expense totals unless you include family",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = draft.family, onCheckedChange = null)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = draft.remarks,
                    onValueChange = { text -> onChange { it.copy(remarks = text) } },
                    label = { Text("Remarks") },
                    placeholder = { Text("For example: Bike stand") },
                    minLines = 2,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                // Tap a quick action to fill Remarks with it; you can still edit the text after.
                QuickRemarksSection(
                    items = quickRemarks,
                    remarks = draft.remarks,
                    snackbar = snackbar,
                    onPick = { text -> onChange { it.copy(remarks = text) } },
                    actions = quickRemarkActions,
                )
            }

            FieldGroup("Associates (optional)") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draft.associate,
                        onValueChange = { text -> onChange { it.copy(associate = text) } },
                        label = { Text("Person") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1.3f),
                    )
                    OutlinedTextField(
                        value = draft.associatedAmountText,
                        onValueChange = { text -> onChange { it.copy(associatedAmountText = text) } },
                        label = { Text("Amount") },
                        prefix = { Text("₹ ") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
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
        )
    }
}

/** A small heading with its field(s) right underneath. */
@Composable
private fun FieldGroup(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

@Composable
private fun TypeTile(
    emoji: String,
    label: String,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) color else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(emoji, fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
