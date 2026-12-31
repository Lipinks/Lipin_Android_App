package com.example.helloworld

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)

/** What the page is showing; changing it fades from one to the other. */
private enum class Phase { LOADING, MISSING, FAILED, READY }

/** Daily entry: the day, how far it's got, the last week, and the form. */
@Composable
fun DayScreen(
    viewModel: RoutineViewModel,
    wardrobe: WardrobeViewModel,
    movies: MoviesViewModel,
    screenTime: ScreenTimeViewModel,
    onOpenWardrobe: () -> Unit,
    /** Opens Arattai with your message for the family group, or null when you've turned that off. */
    onTellFamily: ((LocalTime) -> Unit)?,
    /** Opens your family group in Arattai, to share your live location there. */
    onShareLocation: () -> Unit,
) {
    val date = viewModel.date
    val day = viewModel.day
    // What the sheet says this day's clothes are (after loading or saving), for the outfit queues.
    val saved = (day as? DayState.Ready)?.original
    LaunchedEffect(date, saved) {
        if (saved != null) wardrobe.noteDay(date, Worn.of(saved))
    }
    val changes = viewModel.changedFields.size
    val dirty = changes > 0

    // An action (change day, reload, leave) waiting for "Discard unsaved changes?".
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (dirty) pendingAction = action else action()
    }
    val activity = LocalContext.current as? Activity
    BackHandler(enabled = dirty) { pendingAction = { activity?.finish() } }

    var pickingDate by remember { mutableStateOf(false) }

    // A holiday (a reason typed in Game) tracks the same few entries as a weekend.
    val games = (day as? DayState.Ready)?.options?.get(RoutineField.GAME).orEmpty()
    val tracked = if (day is DayState.Ready) viewModel.entry.progressFields(date, games) else DayEntry.progressFields(date)
    // While the day loads, what the strip already knows about it.
    val progress = if (day is DayState.Ready) DayProgress(date, viewModel.entry.filledCount(tracked), tracked.size)
    else viewModel.recentDays.firstOrNull { it.date == date }
    val collapse = remember { HeaderCollapse() }
    LaunchedEffect(date) { collapse.show() }

    PageFrame(
        header = {
            DayHeader(
                date = date,
                enabled = !viewModel.saving,
                refreshing = viewModel.refreshing && day is DayState.Ready,
                onPickDate = { pickingDate = true },
                onPrevious = { guarded(viewModel::showPreviousDay) },
                onNext = { guarded(viewModel::showNextDay) },
                onRefresh = {
                    guarded(viewModel::refresh)
                    screenTime.load()
                },
            ) {
                Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    EntryBar(progress?.filled ?: 0, progress?.total ?: tracked.size, Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    if (progress?.isComplete == true) {
                        LeftToFill(0)
                    } else {
                        Text(
                            text = "${progress?.filled ?: "–"} of ${progress?.total ?: tracked.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // The last 7 days and today, with what's missing: tap one to open it.
                Box(collapse.modifier) {
                    DaysStrip(
                        days = viewModel.recentDays,
                        open = date,
                        openProgress = progress,
                        enabled = !viewModel.saving,
                        onOpen = { picked -> if (picked != date) guarded { viewModel.showDate(picked) } },
                    )
                }
            }
        },
        saveShowing = dirty || viewModel.saving,
        floating = {
            SaveBar(
                visible = dirty || viewModel.saving,
                saving = viewModel.saving,
                text = "Save $changes change${if (changes == 1) "" else "s"}",
                onSave = viewModel::save,
            )
        },
    ) {
        val phase = when (day) {
            DayState.Loading -> Phase.LOADING
            DayState.Missing -> Phase.MISSING
            is DayState.Failed -> Phase.FAILED
            is DayState.Ready -> Phase.READY
        }
        Crossfade(phase, label = "day") { shown ->
            when (shown) {
                Phase.LOADING -> LoadingCards()
                Phase.MISSING -> MessageCard(
                    emoji = "📅",
                    title = "No row for this date",
                    body = "The row for ${date.format(LONG_DAY)} is not present in the '${SheetConfig.tabName(date.year)}' tab of your sheet.",
                    actionLabel = "Check again",
                    onAction = viewModel::refresh,
                )
                Phase.FAILED -> MessageCard(
                    emoji = "⚠️",
                    title = "Couldn't load this day",
                    body = (day as? DayState.Failed)?.message.orEmpty(),
                    actionLabel = "Try again",
                    onAction = viewModel::refresh,
                )
                Phase.READY -> key(date) {
                    // While fading out to another state the last form has nothing left to show.
                    val ready = viewModel.day as? DayState.Ready
                    if (ready != null) {
                        val locked = viewModel.readOnly
                        Column(Modifier.fillMaxSize()) {
                            // Above the form, so it stays in view however far the day is scrolled.
                            if (locked) LockedBanner(date.year, LOCKED_BANNER_SPACE)
                            RoutineForm(
                                date = date,
                                entry = viewModel.entry,
                                options = ready.options,
                                tracked = tracked,
                                isWeekend = DayEntry.isWeekend(date),
                                holidayReason = viewModel.entry.holidayReason(games),
                                onChange = viewModel::update,
                                wardrobe = wardrobe,
                                movies = movies,
                                topApps = (screenTime.state as? ScreenTimeState.Ready)?.topOn(date),
                                onManageClothes = onOpenWardrobe,
                                onTellFamily = viewModel.entry.time(RoutineField.OFFICE_IN)?.let { officeIn ->
                                    if (onTellFamily == null || date != SheetConfig.logicalDate()) null
                                    else ({
                                        viewModel.onFamilyTold(date)
                                        onTellFamily(officeIn)
                                    })
                                },
                                onShareLocation = onShareLocation.takeIf { date == SheetConfig.logicalDate() },
                                modifier = Modifier.weight(1f).nestedScroll(collapse.connection).viewOnly(locked, viewModel::sayLocked),
                            )
                        }
                    }
                }
            }
        }
    }

    pendingAction?.let { action ->
        DiscardDialog(
            text = "You have changes for this day that aren't saved to the sheet yet.",
            onKeep = { pendingAction = null },
            onDiscard = {
                pendingAction = null
                action()
            },
        )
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
}

@Composable
fun DiscardDialog(text: String, onKeep: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text("Discard changes?") },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onKeep) { Text("Keep editing") } },
    )
}

/** A month calendar limited to [days], normally every date the app can open. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarDialog(
    current: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
    confirmLabel: String = "Open",
    days: ClosedRange<LocalDate> = SheetConfig.FIRST_DAY..SheetConfig.LAST_DAY,
) {
    val state = rememberDatePickerState(
        // A date outside the calendar, like an old purchase typed in the sheet, can't be shown as
        // picked: the picker refuses it. It opens on the nearest month with nothing picked.
        initialSelectedDateMillis = current.takeIf { it in days }?.toUtcMillis(),
        initialDisplayedMonthMillis = current.coerceIn(days).toUtcMillis(),
        yearRange = days.start.year..days.endInclusive.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.toUtcDate() in days
            override fun isSelectableYear(year: Int) = year in days.start.year..days.endInclusive.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onPick(it.toUtcDate()) } ?: onDismiss() },
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(SheetConfig.logicalDate().coerceIn(days)) }) { Text("Today") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    ) {
        DatePicker(state = state)
    }
}

// The date picker works with midnight UTC in milliseconds.
private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.toUtcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

// ---------------------------------------------------------------- days strip

private val SHORT_WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val SPOKEN_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

/**
 * The last 7 days and today. Each day's ring shows how much of it is filled in: blue when it's all
 * there, amber with the count when something's missing.
 */
@Composable
private fun DaysStrip(
    days: List<DayProgress>,
    open: LocalDate,
    openProgress: DayProgress?,
    enabled: Boolean,
    onOpen: (LocalDate) -> Unit,
) {
    val today = SheetConfig.logicalToday()
    val dates = remember(today) { (RecentDays.window(SheetConfig.logicalDate()) + today).distinct() }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
        dates.forEach { date ->
            DayCell(
                date = date,
                // The open day follows the form as you fill it in.
                progress = if (date == open && openProgress != null) openProgress else days.firstOrNull { it.date == date },
                isToday = date == today,
                isOpen = date == open,
                enabled = enabled,
                onClick = { onOpen(date) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    progress: DayProgress?,
    isToday: Boolean,
    isOpen: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val lipin = MaterialTheme.lipin
    val complete = progress?.isComplete == true
    val ring = when {
        complete -> lipin.done
        isToday -> colors.primary
        else -> lipin.pending
    }
    val sweep by animateFloatAsState(
        targetValue = progress?.let { it.filled.toFloat() / it.total } ?: 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "ring",
    )
    val spoken = date.format(SPOKEN_DAY) + when {
        progress == null -> ""
        complete -> ", all filled in"
        else -> ", ${progress.filled} of ${progress.total} filled in"
    }
    Surface(
        selected = isOpen,
        onClick = onClick,
        enabled = enabled,
        shape = TILE_SHAPE,
        color = if (isOpen) colors.surface else Color.Transparent,
        border = if (isOpen) BorderStroke(1.dp, colors.outlineVariant) else null,
        modifier = modifier.semantics { contentDescription = spoken },
    ) {
        Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isToday) "Today" else date.format(SHORT_WEEKDAY),
                style = MaterialTheme.typography.labelSmall,
                color = if (isOpen) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier.size(34.dp).drawBehind {
                    val line = 3.dp.toPx()
                    val inset = line / 2
                    val box = Size(size.width - line, size.height - line)
                    drawArc(colors.surfaceContainerHighest, 0f, 360f, false, Offset(inset, inset), box, style = Stroke(line))
                    if (sweep > 0f) drawArc(ring, -90f, 360f * sweep, false, Offset(inset, inset), box, style = Stroke(line, cap = StrokeCap.Round))
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${date.dayOfMonth}",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isOpen) colors.onSurface else colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = when {
                    progress == null -> " "
                    complete -> "✓"
                    else -> "${progress.filled}/${progress.total}"
                },
                fontSize = 10.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ring,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

// ---------------------------------------------------------------- form

/** All the fields for one day, grouped into cards in the order you fill them. */
@Composable
fun RoutineForm(
    date: LocalDate,
    entry: DayEntry,
    options: Map<RoutineField, List<String>>,
    tracked: List<RoutineField>,
    isWeekend: Boolean,
    holidayReason: String?,
    onChange: ((DayEntry) -> DayEntry) -> Unit,
    wardrobe: WardrobeViewModel?,
    movies: MoviesViewModel?,
    /** The day's most used apps, or null when they aren't known. */
    topApps: List<AppTime>?,
    onManageClothes: () -> Unit,
    /** Shows "Tell family" beside Office in, or null when there's nothing to tell. */
    onTellFamily: (() -> Unit)?,
    /** Shows "Share location" beside Office in before it's filled and Office out after, or null on any day but today. */
    onShareLocation: (() -> Unit)?,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
) {
    @Composable
    fun Time(field: RoutineField, modifier: Modifier = Modifier.fillMaxWidth()) = TimeField(
        label = field.label,
        time = entry.time(field),
        onTimeChange = { t -> onChange { it.withTime(field, t) } },
        modifier = modifier,
    )

    @Composable
    fun Choice(field: RoutineField) = ChoiceField(
        label = field.label,
        value = entry.text(field),
        options = options[field].orEmpty(),
        onValueChange = { v -> onChange { it.withText(field, v) } },
    )

    @Composable
    fun Toggle(field: RoutineField, emoji: String, modifier: Modifier) = ToggleTile(
        emoji = emoji,
        label = field.label,
        checked = entry.isChecked(field),
        onCheckedChange = { v -> onChange { it.withCheck(field, v) } },
        modifier = modifier,
    )

    /** How many of a card's fields still count towards the progress bar and are empty. */
    fun left(vararg fields: RoutineField): Int = fields.count { it in tracked } - entry.filledCount(fields.filter { it in tracked })

    val dayOff = isWeekend || holidayReason != null

    LazyColumn(
        state = list,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = SCREEN_SIDE, top = 4.dp, end = SCREEN_SIDE, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "morning") {
            Section("🌅", "Morning", trailing = { LeftToFill(left(RoutineField.WAKE_UP)) }) {
                Time(RoutineField.WAKE_UP)
                if (DayLayout.of(date.year).hasHobbies) {
                    // From 2027 the sheet has one Hobbies column: its dropdown's choices, a tap each.
                    MultiChoiceField(
                        label = RoutineField.HOBBIES.label,
                        value = entry.text(RoutineField.HOBBIES),
                        options = options[RoutineField.HOBBIES].orEmpty().ifEmpty { Hobbies.USUAL },
                        onChange = { change -> onChange { it.withText(RoutineField.HOBBIES, change(it.text(RoutineField.HOBBIES))) } },
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Toggle(RoutineField.CYCLING, "🚲", Modifier.weight(1f))
                        Toggle(RoutineField.BOOK, "📖", Modifier.weight(1f))
                    }
                }
            }
        }
        if (dayOff) {
            item(key = "day off") {
                if (isWeekend) DayOffCard("🏖️", "Weekend", "No office today. Enjoy!", Modifier.animateItem())
                else DayOffCard("🎉", "Holiday", holidayReason.orEmpty(), Modifier.animateItem())
            }
            if (!isWeekend) item(key = "reason") { HolidayReason(entry, onChange, Modifier.animateItem()) }
        } else {
            item(key = "going") {
                Section(
                    emoji = "🏢",
                    title = "Going to office",
                    modifier = Modifier.animateItem(),
                    trailing = { LeftToFill(left(RoutineField.OFFICE_IN, RoutineField.TRANSPORT_TO_OFFICE)) },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Time(RoutineField.OFFICE_IN, Modifier.weight(1f))
                        // One button that stays put: your location on the way, then the news that you've reached.
                        val beside = Modifier.padding(start = 8.dp)
                        if (entry.time(RoutineField.OFFICE_IN) == null) onShareLocation?.let { ShareLocationButton(it, beside) }
                        else onTellFamily?.let { TellFamilyButton(it, beside) }
                    }
                    Choice(RoutineField.TRANSPORT_TO_OFFICE)
                }
            }
            item(key = "breaks") {
                Section(
                    emoji = "🍱",
                    title = "Lunch & breaks",
                    modifier = Modifier.animateItem(),
                    trailing = {
                        LeftToFill(left(RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO, RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO))
                    },
                ) {
                    TimePair(RoutineField.LUNCH_FROM, RoutineField.LUNCH_TO, entry, onChange)
                    DurationNote("Lunch", entry.time(RoutineField.LUNCH_FROM), entry.time(RoutineField.LUNCH_TO))
                    MultiChoiceField(
                        label = RoutineField.GAME.label,
                        value = entry.text(RoutineField.GAME),
                        options = options[RoutineField.GAME].orEmpty(),
                        onChange = { change -> onChange { it.withText(RoutineField.GAME, change(it.text(RoutineField.GAME))) } },
                    )
                    TimePair(RoutineField.SNACKS_FROM, RoutineField.SNACKS_TO, entry, onChange)
                    DurationNote("Snacks", entry.time(RoutineField.SNACKS_FROM), entry.time(RoutineField.SNACKS_TO))
                }
            }
            item(key = "leaving") {
                Section(
                    emoji = "🏠",
                    title = "Leaving office",
                    modifier = Modifier.animateItem(),
                    trailing = { LeftToFill(left(RoutineField.OFFICE_OUT, RoutineField.TRANSPORT_HOME)) },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Time(RoutineField.OFFICE_OUT, Modifier.weight(1f))
                        // It slides in once you've left, and away again if you clear the time.
                        AnimatedVisibility(visible = onShareLocation != null && entry.time(RoutineField.OFFICE_OUT) != null) {
                            ShareLocationButton(onClick = { onShareLocation?.invoke() }, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    DurationNote("In office", entry.time(RoutineField.OFFICE_IN), entry.time(RoutineField.OFFICE_OUT))
                    Choice(RoutineField.TRANSPORT_HOME)
                }
            }
        }
        item(key = "outfit") {
            OutfitSection(
                wardrobe = wardrobe,
                date = date,
                entry = entry,
                options = options,
                tracked = tracked,
                left = left(RoutineField.SHIRT, RoutineField.PANT, RoutineField.T_SHIRT, RoutineField.SHORTS),
                onChange = onChange,
                onManage = onManageClothes,
            )
        }
        item(key = "night") {
            Section("🌙", "Night", trailing = { LeftToFill(left(RoutineField.SLEEP)) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Time(RoutineField.SLEEP, Modifier.weight(1f))
                    HourglassCheckbox(
                        description = RoutineField.LNS.label,
                        checked = entry.isChecked(RoutineField.LNS),
                        onCheckedChange = { v -> onChange { it.withCheck(RoutineField.LNS, v) } },
                    )
                }
                RemarksField(
                    text = entry.text(RoutineField.REMARKS),
                    onTextChange = { v -> onChange { it.withText(RoutineField.REMARKS, v) } },
                )
                if (movies != null) MoviesField(entry, movies, onChange)
            }
        }
        if (topApps != null) item(key = "top apps") { DayTopApps(date, topApps) }
    }
}

/** The reason typed in Game, which makes a weekday a holiday. Removing it brings the office sections back. */
@Composable
private fun HolidayReason(entry: DayEntry, onChange: ((DayEntry) -> DayEntry) -> Unit, modifier: Modifier = Modifier) {
    Section("📝", "Holiday reason", modifier) {
        // Without the game choices only the reason shows as a chip.
        MultiChoiceField(
            label = "${RoutineField.GAME.label} column",
            value = entry.text(RoutineField.GAME),
            options = emptyList(),
            onChange = { change -> onChange { it.withText(RoutineField.GAME, change(it.text(RoutineField.GAME))) } },
        )
        Note("Working after all? Tap the reason to remove it.")
    }
}

/** Shown on weekends and holidays instead of the office sections. */
@Composable
private fun DayOffCard(emoji: String, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().clip(CARD_SHAPE).background(HeroBrush).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(emoji, fontSize = 34.sp, lineHeight = 42.sp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
        }
    }
}

// Lets Android Studio show the form without signing in.
@Preview(showBackground = true, heightDp = 1400)
@Composable
private fun RoutineFormPreview() {
    RoutineTheme {
        val sample = DayEntry()
            .withTime(RoutineField.WAKE_UP, LocalTime.of(7, 30))
            .withCheck(RoutineField.CYCLING, true)
            .withTime(RoutineField.LUNCH_FROM, LocalTime.of(13, 0))
            .withTime(RoutineField.LUNCH_TO, LocalTime.of(13, 45))
            .withText(RoutineField.TRANSPORT_TO_OFFICE, "Bus")
        val monday = LocalDate.of(2026, 6, 1)
        RoutineForm(
            date = monday,
            entry = sample,
            options = emptyMap(),
            tracked = DayEntry.progressFields(monday),
            isWeekend = false,
            holidayReason = null,
            onChange = {},
            wardrobe = null,
            movies = null,
            topApps = listOf(AppTime("Chrome", 72), AppTime("YouTube", 40)),
            onManageClothes = {},
            onTellFamily = {},
            onShareLocation = {},
        )
    }
}
