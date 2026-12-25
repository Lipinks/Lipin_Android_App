package com.example.helloworld

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlin.math.abs
import kotlinx.coroutines.launch

private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val LONG_DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

/** The whole app: sign-in first, then the day screen. */
@Composable
fun RoutineApp(viewModel: RoutineViewModel = viewModel()) {
    // Opens Google's account picker / "allow access" screen when the ViewModel asks for it.
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentResult(result.resultCode, result.data)
    }
    val consentRequest = viewModel.consentRequest
    LaunchedEffect(consentRequest) {
        if (consentRequest != null) {
            consentLauncher.launch(IntentSenderRequest.Builder(consentRequest).build())
            viewModel.onConsentLaunched()
        }
    }
    // The same for calendar access, asked the first time a happy day goes to the calendar.
    val calendarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onCalendarConsentResult(result.resultCode, result.data)
    }
    val calendarConsent = viewModel.calendarConsent
    LaunchedEffect(calendarConsent) {
        if (calendarConsent != null) {
            calendarLauncher.launch(IntentSenderRequest.Builder(calendarConsent).build())
            viewModel.onCalendarConsentLaunched()
        }
    }
    LaunchedEffect(Unit) { viewModel.startOnce() }

    when (val auth = viewModel.auth) {
        AuthState.Checking -> LoadingScreen()
        is AuthState.SignedOut -> WelcomeScreen(message = auth.message, onSignIn = viewModel::signIn)
        AuthState.SignedIn -> SignedInApp(viewModel)
    }
}

/** The three modules in the bottom bar. */
private enum class Module(val emoji: String, val label: String) {
    ROUTINES("✏️", "Routines"),
    EXPENSES("💸", "Expenses"),
    TASKS("🗂️", "Tasks"),
}

/** Every page, in swipe order: each module's own page, then its analytics. */
private enum class Page(val module: Module, val isAnalytics: Boolean) {
    DAILY_ENTRY(Module.ROUTINES, false),
    ROUTINE_ANALYTICS(Module.ROUTINES, true),
    EXPENSE_ENTRIES(Module.EXPENSES, false),
    EXPENSE_ANALYTICS(Module.EXPENSES, true),
    TASK_DAY(Module.TASKS, false),
    TASK_ANALYTICS(Module.TASKS, true);

    companion object {
        fun of(module: Module, analytics: Boolean): Page = entries.first { it.module == module && it.isAnalytics == analytics }
    }
}

/**
 * The signed-in app: Routines, Expenses and Tasks in the bottom bar, with the open module's 📊
 * Analytics next to it. Swipe between all six pages, or tap the bar. ⚙️ on Daily entry opens Settings.
 */
@Composable
private fun SignedInApp(dayViewModel: RoutineViewModel) {
    val analyticsViewModel = viewModel<AnalyticsViewModel>()
    val expenseViewModel = viewModel<ExpenseViewModel>()
    val taskViewModel = viewModel<TaskViewModel>()
    val wardrobe = viewModel<WardrobeViewModel>()
    val pager = rememberPagerState { Page.entries.size }
    val scope = rememberCoroutineScope()
    val currentPage = Page.entries[pager.currentPage]
    var showingSettings by rememberSaveable { mutableStateOf(false) }
    var showingWardrobe by rememberSaveable { mutableStateOf(false) }

    // Google's "allow Drive access" page, the first time the outfit photos are backed up.
    val driveConsentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        wardrobe.onDriveConsentResult(result.resultCode, result.data)
    }
    val driveConsent = wardrobe.driveConsent
    LaunchedEffect(driveConsent) {
        if (driveConsent != null) {
            wardrobe.onDriveConsentLaunched()
            driveConsentLauncher.launch(IntentSenderRequest.Builder(driveConsent.intentSender).build())
        }
    }
    // The module whose data was last fetched, so moving between its two pages doesn't fetch again.
    var loadedModule by remember { mutableStateOf<Module?>(null) }

    fun showPage(page: Page) {
        scope.launch {
            // The page next door slides in; farther ones switch straight away.
            if (abs(page.ordinal - pager.currentPage) == 1) pager.animateScrollToPage(page.ordinal)
            else pager.scrollToPage(page.ordinal)
        }
    }

    if (showingSettings) {
        BackHandler { showingSettings = false }
        SettingsScreen(onClose = { showingSettings = false })
        return
    }
    if (showingWardrobe) {
        BackHandler { showingWardrobe = false }
        val options = (dayViewModel.day as? DayState.Ready)?.options.orEmpty()
        WardrobeScreen(
            wardrobe = wardrobe,
            options = GarmentKind.entries.associateWith { options[it.field].orEmpty() },
            onClose = { showingWardrobe = false },
        )
        return
    }

    // The expense form covers the whole screen: no bottom bar and no swiping while it's open.
    val editingExpense = expenseViewModel.draft != null && expenseViewModel.state is ExpenseState.Ready

    // Fetch fresh data when you land on a page, not while it slides past.
    LaunchedEffect(pager.settledPage) {
        val page = Page.entries[pager.settledPage]
        when (page.module) {
            Module.ROUTINES -> if (page.isAnalytics) analyticsViewModel.reload()
            Module.EXPENSES -> if (loadedModule != Module.EXPENSES) expenseViewModel.reload()
            Module.TASKS -> if (loadedModule != Module.TASKS) taskViewModel.reload()
        }
        loadedModule = page.module
    }

    // Back: from analytics to its module, then from any module to Daily entry.
    BackHandler(enabled = currentPage != Page.DAILY_ENTRY) {
        showPage(if (currentPage.isAnalytics) Page.of(currentPage.module, analytics = false) else Page.DAILY_ENTRY)
    }

    val bandColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    // Every page header can open Settings.
    CompositionLocalProvider(LocalOpenSettings provides { showingSettings = true }) {
        Scaffold(
            bottomBar = {
                if (!editingExpense) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        Module.entries.forEach { module ->
                            val main = Page.of(module, analytics = false)
                            // Routines shows how many of the last 7 days are incomplete.
                            val badge = if (module == Module.ROUTINES) dayViewModel.incompleteDays.size else 0
                            if (module == currentPage.module) {
                                // The open module and its Analytics share one band.
                                val analytics = Page.of(module, analytics = true)
                                Row(
                                    modifier = Modifier
                                        .weight(2f)
                                        .drawBehind {
                                            val inset = 6.dp.toPx()
                                            drawRoundRect(
                                                color = bandColor,
                                                topLeft = Offset(0f, inset),
                                                size = Size(size.width, size.height - 2 * inset),
                                                cornerRadius = CornerRadius(24.dp.toPx()),
                                            )
                                        },
                                    // Same gap as between the other items, so all four stay equally wide.
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PageItem(currentPage == main, { showPage(main) }, module.emoji, module.label, badge)
                                    PageItem(currentPage == analytics, { showPage(analytics) }, "📊", "Analytics")
                                }
                            } else {
                                PageItem(currentPage == main, { showPage(main) }, module.emoji, module.label, badge)
                            }
                        }
                    }
                }
            },
            // Each page draws its own coloured header under the status bar.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            HorizontalPager(
                state = pager,
                userScrollEnabled = !editingExpense,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding),
            ) { index ->
                when (Page.entries[index]) {
                    Page.DAILY_ENTRY -> DayScreen(dayViewModel, wardrobe, onOpenWardrobe = { showingWardrobe = true })
                    Page.ROUTINE_ANALYTICS -> AnalyticsScreen(analyticsViewModel)
                    Page.EXPENSE_ENTRIES -> ExpensesScreen(expenseViewModel, ExpenseView.ENTRIES)
                    Page.EXPENSE_ANALYTICS -> ExpensesScreen(expenseViewModel, ExpenseView.ANALYTICS)
                    Page.TASK_DAY -> TasksScreen(taskViewModel, TaskView.DAY)
                    Page.TASK_ANALYTICS -> TasksScreen(taskViewModel, TaskView.ANALYTICS)
                }
            }
        }
    }
}

/** One bottom-bar item: an emoji icon (with a count badge when [badge] > 0) and a label. */
@Composable
private fun RowScope.PageItem(selected: Boolean, onClick: () -> Unit, emoji: String, label: String, badge: Int = 0) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = {
            BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) {
                Text(emoji, fontSize = 20.sp)
            }
        },
        label = { Text(label, maxLines = 1) },
    )
}

@Composable
private fun LoadingScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(HeaderGradient)),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(color = Color.White)
    }
}

@Composable
fun WelcomeScreen(message: String?, onSignIn: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(HeaderGradient))
            .systemBarsPadding()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("❤️", fontSize = 72.sp)
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = "Fill in your day as it happens. Everything goes straight into your Google Sheet.",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onSignIn,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1F2937)),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
            ) {
                Text("Sign in with Google", style = MaterialTheme.typography.titleMedium)
            }
            if (message != null) {
                Surface(color = Color.White.copy(alpha = 0.15f), shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = message,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayScreen(viewModel: RoutineViewModel, wardrobe: WardrobeViewModel, onOpenWardrobe: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    val date = viewModel.date
    val day = viewModel.day
    // What the sheet says this day's clothes are (after loading or saving), for the outfit queues.
    val saved = (day as? DayState.Ready)?.original
    LaunchedEffect(date, saved) {
        if (saved != null) wardrobe.noteDay(date, Worn.of(saved))
    }
    val changes = viewModel.changedFields
    val dirty = changes.isNotEmpty()
    val busy = viewModel.saving || day == DayState.Loading

    // An action (change day, reload, leave) waiting for "Discard unsaved changes?".
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (dirty) pendingAction = action else action()
    }
    val activity = LocalContext.current as? Activity
    BackHandler(enabled = dirty) { pendingAction = { activity?.finish() } }

    var pickingDate by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            // A holiday (a reason typed in Game) tracks the same few entries as a weekend.
            val tracked = when (day) {
                is DayState.Ready -> viewModel.entry.progressFields(date, day.options[RoutineField.GAME].orEmpty())
                else -> DayEntry.progressFields(date)
            }
            DayHeader(
                date = date,
                filled = if (day is DayState.Ready) viewModel.entry.filledCount(tracked) else 0,
                total = tracked.size,
                enabled = !busy,
                onPickDate = { pickingDate = true },
                onPrevious = { guarded(viewModel::showPreviousDay) },
                onNext = { guarded(viewModel::showNextDay) },
                onRefresh = { guarded(viewModel::refresh) },
            )
        },
        floatingActionButton = {
            if (dirty || viewModel.saving) {
                ExtendedFloatingActionButton(
                    onClick = viewModel::save,
                    icon = {
                        if (viewModel.saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current,
                            )
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null)
                        }
                    },
                    text = {
                        Text(
                            if (viewModel.saving) "Saving…"
                            else "Save ${changes.size} change${if (changes.size == 1) "" else "s"}"
                        )
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Any of the last 7 days still missing entries: tap one to open it.
            if (viewModel.incompleteDays.isNotEmpty()) {
                IncompleteDaysBar(
                    days = viewModel.incompleteDays,
                    open = date,
                    onOpen = { picked -> if (picked != date) guarded { viewModel.showDate(picked) } },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                when (day) {
                    DayState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    DayState.Missing -> MessageCard(
                        emoji = "📅",
                        title = "No row for this date",
                        body = "The row for ${date.format(WEEKDAY)}, ${date.format(LONG_DATE)} is not " +
                            "present in the '${SheetConfig.TAB_NAME}' tab of your sheet.",
                        actionLabel = "Check again",
                        onAction = viewModel::refresh,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    is DayState.Failed -> MessageCard(
                        emoji = "⚠️",
                        title = "Couldn't load this day",
                        body = day.message,
                        actionLabel = "Try again",
                        onAction = viewModel::refresh,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    is DayState.Ready -> RoutineForm(
                        entry = viewModel.entry,
                        options = day.options,
                        isWeekend = DayEntry.isWeekend(date),
                        holidayReason = viewModel.entry.holidayReason(day.options[RoutineField.GAME].orEmpty()),
                        onChange = viewModel::update,
                        outfitPicker = {
                            OutfitPicker(
                                wardrobe = wardrobe,
                                current = Worn.of(viewModel.entry),
                                onPick = { garment ->
                                    val kind = garment.kind
                                    if (kind != null) viewModel.update { it.withText(kind.field, garment.name) }
                                },
                                onManage = onOpenWardrobe,
                            )
                        },
                    )
                }
            }
        }
    }

    pendingAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text("Discard changes?") },
            text = { Text("You have changes for this day that aren't saved to the sheet yet.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingAction = null
                    action()
                }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) { Text("Keep editing") }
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

/** A month calendar limited to 2026. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarDialog(
    current: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
    confirmLabel: String = "Open",
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current.toUtcMillis(),
        yearRange = SheetConfig.FIRST_DAY.year..SheetConfig.LAST_DAY.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = SheetConfig.isInRange(utcTimeMillis.toUtcDate())
            override fun isSelectableYear(year: Int) =
                year in SheetConfig.FIRST_DAY.year..SheetConfig.LAST_DAY.year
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
                TextButton(onClick = { onPick(SheetConfig.logicalToday()) }) { Text("Today") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    ) {
        DatePicker(state = state)
    }
}

private val DONE_BLUE = Color(0xFF2563EB)

/** A small ring that fills as entries are made, and becomes a blue tick when all are done. */
@Composable
private fun ProgressBadge(filled: Int, total: Int) {
    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
        if (filled >= total) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "All $total entries done",
                    tint = DONE_BLUE,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else {
            CircularProgressIndicator(
                progress = { filled / total.toFloat() },
                modifier = Modifier.size(22.dp),
                color = Color.White,
                strokeWidth = 3.dp,
                trackColor = Color.White.copy(alpha = 0.3f),
            )
        }
    }
}

// The date picker works with midnight UTC in milliseconds.
private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.toUtcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** The coloured header: day name, date, arrows to move between days, and progress. */
private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)

/** "Incomplete" marker: a chip per unfinished day among the last 7, with how far it got. */
@Composable
private fun IncompleteDaysBar(days: List<IncompleteDay>, open: LocalDate, onOpen: (LocalDate) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(top = 10.dp, bottom = 8.dp)) {
            Text(
                text = "⚠️ Incomplete: ${days.size} of the last ${RecentDays.COUNT} days",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(days, key = { it.date.toString() }) { day ->
                    FilterChip(
                        selected = day.date == open,
                        onClick = { onOpen(day.date) },
                        label = { Text("${day.date.format(SHORT_DAY)} · ${day.filled}/${day.total}") },
                    )
                }
            }
        }
    }
}

@Composable
private fun DayHeader(
    date: LocalDate,
    filled: Int,
    total: Int,
    enabled: Boolean,
    onPickDate: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRefresh: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(HeaderGradient))
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val canGoBack = enabled && date.isAfter(SheetConfig.FIRST_DAY)
                val canGoForward = enabled && date.isBefore(SheetConfig.LAST_DAY)
                IconButton(onClick = onPrevious, enabled = canGoBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Previous day",
                        tint = Color.White.copy(alpha = if (canGoBack) 1f else 0.35f),
                    )
                }
                // Tap the day and date to open the calendar; swipe them for the day before or after.
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .swipeSideways(
                            enabled = enabled,
                            onPrevious = { if (canGoBack) onPrevious() },
                            onNext = { if (canGoForward) onNext() },
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = enabled, onClickLabel = "Pick a date", onClick = onPickDate)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = date.format(WEEKDAY),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = date.format(LONG_DATE),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Default.DateRange,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                IconButton(onClick = onNext, enabled = canGoForward) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Next day",
                        tint = Color.White.copy(alpha = if (canGoForward) 1f else 0.35f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LinearProgressIndicator(
                    progress = { filled / total.toFloat() },
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(CircleShape),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.3f),
                    drawStopIndicator = {},
                )
                Spacer(Modifier.width(12.dp))
                Text("$filled / $total", color = Color.White, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(10.dp))
                ProgressBadge(filled = filled, total = total)
                IconButton(onClick = onRefresh, enabled = enabled) {
                    Icon(Icons.Default.Refresh, "Reload from sheet", tint = Color.White)
                }
                SettingsButton()
            }
        }
    }
}

/** All the fields for one day, grouped into cards in the order you fill them. */
@Composable
fun RoutineForm(
    entry: DayEntry,
    options: Map<RoutineField, List<String>>,
    isWeekend: Boolean,
    onChange: ((DayEntry) -> DayEntry) -> Unit,
    holidayReason: String? = null,
    outfitPicker: @Composable () -> Unit = {},
) {
    @Composable
    fun Time(field: RoutineField) = TimeField(
        label = field.label,
        time = entry.time(field),
        onTimeChange = { t -> onChange { it.withTime(field, t) } },
        modifier = Modifier.fillMaxWidth(),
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Section("🌅", "Morning") {
                Time(RoutineField.WAKE_UP)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Toggle(RoutineField.CYCLING, "🚲", Modifier.weight(1f))
                    Toggle(RoutineField.BOOK, "📖", Modifier.weight(1f))
                }
            }
        }
        if (isWeekend) {
            item { DayOffCard("🏖️", "WEEKEND", "No office today. Enjoy!") }
        } else if (holidayReason != null) {
            item { DayOffCard("🎉", "HOLIDAY", holidayReason) }
            item { HolidayReason(entry, onChange) }
        } else {
            officeSections(entry, options, onChange, { Time(it) }, { Choice(it) })
        }
        item {
            Section("👕", "Outfit") {
                outfitPicker()
                Choice(RoutineField.SHIRT)
                Choice(RoutineField.PANT)
                Choice(RoutineField.T_SHIRT)
                Choice(RoutineField.SHORTS)
            }
        }
        item {
            Section("🌙", "Night") {
                Time(RoutineField.SLEEP)
                // Columns AB ("M") and AC ("SE").
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Toggle(RoutineField.HAPPY, "😃", Modifier.weight(1f))
                    Toggle(RoutineField.SE, "❄️", Modifier.weight(1f))
                }
                RemarksField(
                    text = entry.text(RoutineField.REMARKS),
                    onTextChange = { v -> onChange { it.withText(RoutineField.REMARKS, v) } },
                )
                PlainTextField(
                    label = RoutineField.MOVIES.label,
                    value = entry.text(RoutineField.MOVIES),
                    onValueChange = { v -> onChange { it.withText(RoutineField.MOVIES, v) } },
                )
            }
        }
    }
}

/** The reason typed in Game, which makes a weekday a holiday. Removing it brings the office sections back. */
@Composable
private fun HolidayReason(entry: DayEntry, onChange: ((DayEntry) -> DayEntry) -> Unit) {
    Section("📝", "Holiday reason") {
        // Without the game choices only the reason shows as a chip.
        MultiChoiceField(
            label = "${RoutineField.GAME.label} column",
            value = entry.text(RoutineField.GAME),
            options = emptyList(),
            onChange = { change -> onChange { it.withText(RoutineField.GAME, change(it.text(RoutineField.GAME))) } },
        )
        Text(
            text = "Working after all? Tap the reason to remove it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Shown on weekends and holidays instead of the office sections. */
@Composable
private fun DayOffCard(emoji: String, title: String, subtitle: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(HeaderGradient))
            .padding(horizontal = 20.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(emoji, fontSize = 40.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 4.sp,
                color = Color.White,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

/** Going to office, Lunch & breaks, and Leaving office: weekdays only. */
private fun LazyListScope.officeSections(
    entry: DayEntry,
    options: Map<RoutineField, List<String>>,
    onChange: ((DayEntry) -> DayEntry) -> Unit,
    time: @Composable (RoutineField) -> Unit,
    choice: @Composable (RoutineField) -> Unit,
) {
    item {
        Section("🏢", "Going to office") {
            time(RoutineField.OFFICE_IN)
            choice(RoutineField.TRANSPORT_TO_OFFICE)
        }
    }
    item {
        Section("🍱", "Lunch & breaks") {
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
    item {
        Section("🏠", "Leaving office") {
            time(RoutineField.OFFICE_OUT)
            DurationNote("In office", entry.time(RoutineField.OFFICE_IN), entry.time(RoutineField.OFFICE_OUT))
            choice(RoutineField.TRANSPORT_HOME)
        }
    }
}

@Composable
fun MessageCard(
    emoji: String,
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.padding(24.dp), shape = RoundedCornerShape(24.dp)) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(emoji, fontSize = 48.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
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
            .withText(RoutineField.TRANSPORT_TO_OFFICE, "Palladam Cab")
        RoutineForm(entry = sample, options = emptyMap(), isWeekend = false, onChange = {})
    }
}
