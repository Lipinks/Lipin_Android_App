package com.example.helloworld

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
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
fun TasksScreen(viewModel: TaskViewModel, view: TaskView) {
    val date = viewModel.date
    var pickingDate by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (viewModel.isDirty) pendingAction = action else action()
    }
    val loaded = viewModel.state is TaskState.Ready
    val busy = viewModel.saving || viewModel.moving || viewModel.state is TaskState.Loading
    val saveShowing = view == TaskView.DAY && (viewModel.canSave || viewModel.saving)

    PageFrame(
        header = {
            if (view == TaskView.DAY) {
                DayHeader(
                    date = date,
                    enabled = !busy,
                    refreshing = viewModel.refreshing && loaded,
                    onPickDate = { pickingDate = true },
                    onPrevious = { guarded(viewModel::showPreviousDay) },
                    onNext = { guarded(viewModel::showNextDay) },
                    onRefresh = { guarded { viewModel.reload(discard = true) } },
                    prefix = "Tasks · ",
                ) { Spacer(Modifier.height(4.dp)) }
            } else {
                PageHeader(
                    title = "Task analytics",
                    actions = {
                        RefreshButton(viewModel.refreshing && loaded, onRefresh = { guarded { viewModel.reload(discard = true) } }, enabled = !busy)
                        OthersButton()
                    },
                ) {
                    MonthStrip(viewModel.analyticsMonth, viewModel::selectAnalyticsMonth, allLabel = "All ${date.year}", year = date.year)
                }
            }
        },
        saveShowing = saveShowing,
        floating = {
            SaveBar(
                visible = saveShowing,
                saving = viewModel.saving,
                text = "Save",
                onSave = viewModel::save,
            )
        },
    ) {
        when (val state = viewModel.state) {
            TaskState.Loading -> LoadingCards(heights = listOf(170.dp, 230.dp, 280.dp))
            is TaskState.Failed -> MessageCard(
                emoji = "⚠️",
                title = "Couldn't load tasks",
                body = state.message,
                actionLabel = "Try again",
                onAction = { viewModel.reload() },
            )
            is TaskState.Ready -> if (view == TaskView.ANALYTICS) {
                TaskAnalytics(data = state.data, month = viewModel.analyticsMonth)
            } else when (val status = viewModel.status) {
                DayStatus.Missing, null -> MessageCard(
                    emoji = "📅",
                    title = "No row for this date",
                    body = "The row for ${date.format(LONG_DAY)} ${date.year} is not present in the " +
                        "'${TaskConfig.tabName(date.year)}' tab of your sheet.",
                    actionLabel = "Check again",
                    onAction = { viewModel.reload() },
                )
                is DayStatus.Blocked -> MessageCard(
                    emoji = "⏮️",
                    title = "Fill ${status.firstEmpty.format(LONG_DAY)} first",
                    body = "That day is still empty. Days are filled in order so the task merges and " +
                        "day counts stay right.",
                    actionLabel = "Go to ${status.firstEmpty.format(TASK_WEEKDAY)}",
                    onAction = { viewModel.showDate(status.firstEmpty) },
                )
                DayStatus.GapInPast -> MessageCard(
                    emoji = "🧩",
                    title = "Fill this day in the sheet",
                    body = "This day is empty, but later days already have tasks. Setting it here would " +
                        "upset their merges and day counts, so please fill it in the sheet itself.",
                    actionLabel = "Check again",
                    onAction = { viewModel.reload() },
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
        DiscardDialog(
            text = "This day has changes that aren't saved to the sheet yet.",
            onKeep = { pendingAction = null },
            onDiscard = {
                pendingAction = null
                action()
            },
        )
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
    val locked = viewModel.readOnly
    Column(Modifier.fillMaxSize()) {
        // Above the list, so it stays in view however far the day is scrolled.
        if (locked) LockedBanner(date.year, LOCKED_BANNER_SPACE)
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().viewOnly(locked, viewModel::sayLocked),
            contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (error != null) item(key = "error") { ErrorBanner(error) }

            val misplaced = viewModel.misplacedNoWork
            if (misplaced.isNotEmpty()) {
                item(key = "misplaced") { MisplacedCard(misplaced, viewModel.moving, viewModel::moveNoWork, viewModel::leaveNoWork) }
            }

            item(key = "no work") { NoWorkBox(draft.noWork, enabled = viewModel.canChangeTask, onChange = viewModel::setNoWork) }

            item(key = "remarks") {
                Section("📝", "What did you do?") {
                    AppTextField(
                        value = draft.remarks,
                        onValueChange = viewModel::updateRemarks,
                        placeholder = "For example: Http server AI review",
                        minLines = 3,
                        modifier = Modifier.semantics { contentDescription = "Remarks" },
                    )
                }
            }

            item(key = "task") {
                Section("🗂️", "Task") {
                    if (status == DayStatus.Past && own != null) {
                        TaskChip(name = own.task, color = own.color, selected = true, onClick = {})
                        Note("Day ${row.count ?: "?"} of ${own.task}. The task can only be changed on your latest day; remarks can be edited here.")
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            data.tasks.filterNot { NoWork.isTask(it.task) }.forEach { block ->
                                TaskChip(
                                    name = block.task,
                                    color = block.color,
                                    selected = !draft.noWork && !draft.creatingNew && draft.selected == block.task,
                                    enabled = !draft.noWork,
                                    onClick = { viewModel.selectTask(block.task) },
                                )
                            }
                            TaskChip(
                                name = "New task",
                                color = null,
                                selected = !draft.noWork && draft.creatingNew,
                                enabled = !draft.noWork,
                                onClick = viewModel::startNewTask,
                            )
                        }
                        AnimatedVisibility(draft.creatingNew && !draft.noWork) { NewTaskFields(draft, viewModel) }
                        PlanPreview(status, own, row, plan, data)
                    }
                }
            }

            item(key = "before") { DaysBefore(data, row.row) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewTaskFields(draft: TaskDraft, viewModel: TaskViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LabelledTextField("New task name", draft.newName, viewModel::updateNewName, singleLine = true)
        Note("Colour in the sheet")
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
        plan is TaskPlan.Start && NoWork.isTask(plan.name) -> "✨ New task ${plan.name} · day 1, in light grey."
        plan is TaskPlan.Start -> "✨ New task ${plan.name} · day 1, in the colour you picked."
        status == DayStatus.Latest && own != null && NoWork.isTask(own.task) -> "${own.task} · day ${row.count ?: "?"}. Untick No work to pick a task."
        status == DayStatus.Latest && own != null -> "${own.task} · day ${row.count ?: "?"}. Pick another task to change it."
        else -> "Pick the task this day belongs to."
    }
    Surface(
        shape = TILE_SHAPE,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
    }
}

/** The box at the top: ticked, the day goes to the task "No work" and the task list is frozen. */
@Composable
private fun NoWorkBox(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (checked) colors.primaryContainer else colors.surface, label = "no work")
    val tick = rememberTick()
    Surface(
        checked = checked,
        onCheckedChange = {
            tick()
            onChange(it)
        },
        enabled = enabled,
        shape = CARD_SHAPE,
        color = fill,
        contentColor = if (checked) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, if (checked) fill else colors.outlineVariant),
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Checkbox },
    ) {
        Row(Modifier.padding(start = 16.dp, top = 10.dp, end = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            EmojiBadge("💤")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(NoWork.TASK, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = when {
                        !enabled -> "Can only be changed on your latest day"
                        checked -> "This day goes to the task \"${NoWork.TASK}\""
                        else -> "Tick it when there was nothing to do"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Checkbox(checked = checked, onCheckedChange = null, enabled = enabled) }
        }
    }
}

/** Offers to move the days that say "No work" from other tasks to their own, all at once. */
@Composable
private fun MisplacedCard(days: List<TaskRow>, moving: Boolean, onMove: () -> Unit, onLeave: () -> Unit) {
    val one = days.size == 1
    val from = days.first().date.format(SHORT_DATE)
    Section("🧹", if (one) "1 day says \"No work\"" else "${days.size} days say \"No work\"") {
        Text(
            text = (if (one) "$from is under another task in your sheet. " else "They're under other tasks in your sheet, $from to ${days.last().date.format(SHORT_DATE)}. ") +
                "Moving ${if (one) "it" else "them"} to the task \"No work\" also corrects the other tasks' day counts.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onMove, enabled = !moving) { Text(if (moving) "Moving…" else "Move to No work") }
            TextButton(onClick = onLeave, enabled = !moving) { Text("Leave") }
        }
    }
}

/** A task name on its sheet colour, with a ring when it's chosen. Same width chosen or not. */
@Composable
private fun TaskChip(name: String, color: Color?, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val edge by animateColorAsState(if (selected) colors.primary else Color.Transparent, label = "task")
    val tick = rememberTick()
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(
            selected = selected,
            onClick = {
                tick()
                onClick()
            },
            enabled = enabled,
            modifier = Modifier.alpha(if (enabled) 1f else 0.4f),
            shape = CHIP_SHAPE,
            color = color ?: colors.surfaceVariant,
            contentColor = if (color != null) CHIP_TEXT else colors.onSurfaceVariant,
            border = BorderStroke(2.5.dp, edge),
        ) {
            Row(Modifier.height(40.dp).padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (color != null) TickCircle(selected) else Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The 7 days before this one, for context: a coloured line per day, joined where the task carried on. */
@Composable
private fun DaysBefore(data: TaskData, beforeRow: Int) {
    val recent = remember(data, beforeRow) {
        ((beforeRow - 1) downTo 2).asSequence()
            .mapNotNull { r -> data.row(r)?.let { it to data.blockAt(r) } }
            .filter { (_, block) -> block != null }
            .take(7)
            .toList()
    }
    if (recent.isEmpty()) return
    Section("🕑", "Days before") {
        Column {
            recent.forEachIndexed { i, (row, block) ->
                val color = block?.color ?: MaterialTheme.colorScheme.outlineVariant
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        Modifier
                            // A gap where one task ends and another starts.
                            .padding(top = if (i > 0 && recent[i - 1].second != block) 2.dp else 0.dp)
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(color),
                    )
                    Column(Modifier.weight(1f).padding(start = 12.dp, top = 7.dp, bottom = 7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = block?.task.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Note("${row.date.format(SHORT_DATE)} · day ${row.count ?: "?"}")
                        }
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
}
