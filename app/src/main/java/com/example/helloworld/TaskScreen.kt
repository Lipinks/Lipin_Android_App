package com.example.helloworld

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TASK_WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val TASK_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
private val SHORT_DATE = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val CHIP_TEXT = Color(0xFF1F2937)

/** The Tasks tab: what you did at the office each day, and which task it belonged to. */
@Composable
fun TasksScreen(viewModel: TaskViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    val date = viewModel.date
    var pickingDate by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (viewModel.isDirty) pendingAction = action else action()
    }
    val busy = viewModel.saving || viewModel.state is TaskState.Loading

    Scaffold(
        topBar = {
            TaskHeader(
                view = viewModel.view,
                onViewChange = viewModel::selectView,
                date = date,
                enabled = !busy,
                refreshing = viewModel.refreshing,
                onPrevious = { guarded(viewModel::showPreviousDay) },
                onNext = { guarded(viewModel::showNextDay) },
                onPickDate = { pickingDate = true },
                onRefresh = { guarded(viewModel::reload) },
            )
        },
        floatingActionButton = {
            if (viewModel.view == TaskView.DAY && (viewModel.canSave || viewModel.saving)) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::save,
                    icon = {
                        if (viewModel.saving) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null)
                        }
                    },
                    text = { Text(if (viewModel.saving) "Saving…" else "Save") },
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
                TaskState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is TaskState.Failed -> MessageCard(
                    emoji = "⚠️",
                    title = "Couldn't load tasks",
                    body = state.message,
                    actionLabel = "Try again",
                    onAction = viewModel::reload,
                    modifier = Modifier.align(Alignment.Center),
                )
                is TaskState.Ready -> if (viewModel.view == TaskView.ANALYTICS) {
                    TaskAnalytics(
                        data = state.data,
                        month = viewModel.analyticsMonth,
                        onSelectMonth = viewModel::selectAnalyticsMonth,
                    )
                } else when (val status = viewModel.status) {
                    DayStatus.Missing, null -> MessageCard(
                        emoji = "📅",
                        title = "No row for this date",
                        body = "The row for ${date.format(LONG_DAY)} ${date.year} is not present in the " +
                            "'${TaskConfig.TAB_NAME}' tab of your sheet.",
                        actionLabel = "Check again",
                        onAction = viewModel::reload,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    is DayStatus.Blocked -> MessageCard(
                        emoji = "⏮️",
                        title = "Fill ${status.firstEmpty.format(LONG_DAY)} first",
                        body = "That day is still empty. Days are filled in order so the task merges and " +
                            "day counts stay right.",
                        actionLabel = "Go to ${status.firstEmpty.format(TASK_WEEKDAY)}",
                        onAction = { viewModel.showDate(status.firstEmpty) },
                        modifier = Modifier.align(Alignment.Center),
                    )
                    DayStatus.GapInPast -> MessageCard(
                        emoji = "🧩",
                        title = "Fill this day in the sheet",
                        body = "This day is empty, but later days already have tasks. Setting it here would " +
                            "upset their merges and day counts, so please fill it in the sheet itself.",
                        actionLabel = "Check again",
                        onAction = viewModel::reload,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> {
                        val draft = viewModel.draft
                        if (draft != null) {
                            TaskForm(
                                data = state.data,
                                date = date,
                                status = status,
                                draft = draft,
                                plan = viewModel.plan,
                                error = viewModel.error,
                                viewModel = viewModel,
                            )
                        }
                    }
                }
            }
        }
    }

    if (pickingDate) {
        CalendarDialog(
            current = date,
            onDismiss = { pickingDate = false },
            onPick = { picked ->
                pickingDate = false
                if (picked != date) guarded { viewModel.showDate(picked) }
            },
        )
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text("Discard changes?") },
            text = { Text("This day has changes that aren't saved to the sheet yet.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingAction = null
                    action()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Keep editing") } },
        )
    }
}

@Composable
private fun TaskHeader(
    view: TaskView,
    onViewChange: (TaskView) -> Unit,
    date: LocalDate,
    enabled: Boolean,
    refreshing: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onPickDate: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(HeaderGradient))
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        if (view == TaskView.DAY) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val canGoBack = enabled && date.isAfter(SheetConfig.FIRST_DAY)
                val canGoForward = enabled && date.isBefore(SheetConfig.LAST_DAY)
                IconButton(onClick = onPrevious, enabled = canGoBack) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day", tint = Color.White.copy(alpha = if (canGoBack) 1f else 0.35f))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = enabled, onClickLabel = "Pick a date", onClick = onPickDate)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("🗂️ Tasks", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
                    Text(date.format(TASK_WEEKDAY), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(date.format(TASK_DATE), style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.DateRange, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                    }
                }
                IconButton(onClick = onNext, enabled = canGoForward) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day", tint = Color.White.copy(alpha = if (canGoForward) 1f else 0.35f))
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text("🗂️ Tasks", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f))
                Text("Analytics", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Days spent on each task", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
            }
        }
        Spacer(Modifier.height(8.dp))
        // Day | Analytics switch, and reload.
        Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderSwitch(
                options = listOf(TaskView.DAY to "📝  Day", TaskView.ANALYTICS to "📊  Analytics"),
                selected = view,
                onSelect = onViewChange,
                modifier = Modifier.weight(1f),
            )
            if (refreshing) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh, enabled = enabled) {
                    Icon(Icons.Default.Refresh, "Reload from sheet", tint = Color.White)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskForm(
    data: TaskData,
    date: LocalDate,
    status: DayStatus,
    draft: TaskDraft,
    plan: TaskPlan?,
    error: String?,
    viewModel: TaskViewModel,
) {
    val row = data.row(date) ?: return
    val own = data.blockAt(row.row)
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (error != null) item { ErrorBanner(error) }

        item {
            Section("📝", "What did you do?") {
                OutlinedTextField(
                    value = draft.remarks,
                    onValueChange = viewModel::updateRemarks,
                    label = { Text("Remarks") },
                    placeholder = { Text("For example: Http server AI review") },
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            Section("🗂️", "Task") {
                if (status == DayStatus.Past && own != null) {
                    TaskChip(name = own.task, color = own.color, selected = true, onClick = {})
                    Text(
                        text = "Day ${row.count ?: "?"} of ${own.task}. The task can only be changed on your latest day; remarks can be edited here.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        data.tasks.forEach { block ->
                            TaskChip(
                                name = block.task,
                                color = block.color,
                                selected = !draft.creatingNew && draft.selected == block.task,
                                onClick = { viewModel.selectTask(block.task) },
                            )
                        }
                        TaskChip(
                            name = "+ New task",
                            color = null,
                            selected = draft.creatingNew,
                            onClick = viewModel::startNewTask,
                        )
                    }
                    if (draft.creatingNew) {
                        NewTaskFields(draft, viewModel)
                    }
                    PlanPreview(status, own, row, plan, data)
                }
            }
        }

        item { RecentDays(data, row.row) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewTaskFields(draft: TaskDraft, viewModel: TaskViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = draft.newName,
            onValueChange = viewModel::updateNewName,
            label = { Text("New task name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Colour in the sheet", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TASK_COLORS.forEach { color ->
                val selected = color == draft.newColor
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = CircleShape,
                        )
                        .clickable(onClickLabel = "Use this colour") { viewModel.pickColor(color) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Default.Check, contentDescription = "Selected", tint = CHIP_TEXT, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Says in plain words what saving will do: merge, a new block, or a new task. */
@Composable
private fun PlanPreview(status: DayStatus, own: TaskBlock?, row: TaskRow, plan: TaskPlan?, data: TaskData) {
    val text = when {
        plan is TaskPlan.Continue -> {
            val from = data.row(plan.block.start)?.date?.format(SHORT_DATE)
            "↪ Continues ${plan.name} from the day before · day ${plan.count}. The Task cell will be merged with the block that started $from."
        }
        plan is TaskPlan.Resume -> "🔁 Back to ${plan.name} after a break · day ${plan.count}. A new block in its colour."
        plan is TaskPlan.Start -> "✨ New task ${plan.name} · day 1, in the colour you picked."
        status == DayStatus.Latest && own != null -> "${own.task} · day ${row.count ?: "?"}. Pick another task to change it."
        else -> "Pick the task this day belongs to."
    }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(12.dp),
        )
    }
}

/** A task name on its sheet colour; a check and a ring when selected. */
@Composable
private fun TaskChip(name: String, color: Color?, selected: Boolean, onClick: () -> Unit) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        color = color ?: MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (color != null) CHIP_TEXT else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The 7 days before this one, for context. */
@Composable
private fun RecentDays(data: TaskData, beforeRow: Int) {
    val recent = ((beforeRow - 1) downTo 2).asSequence()
        .mapNotNull { r -> data.row(r)?.let { it to data.blockAt(r) } }
        .filter { (_, block) -> block != null }
        .take(7)
        .toList()
    if (recent.isEmpty()) return
    Section("🕑", "Days before") {
        recent.forEach { (row, block) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(block?.color ?: MaterialTheme.colorScheme.outlineVariant),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${row.date.format(SHORT_DATE)} · ${block?.task} · day ${row.count ?: "?"}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = row.remarks.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
