package com.example.helloworld

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalTime
import kotlin.math.abs
import kotlinx.coroutines.launch

/** The whole app: sign-in first, then the pages. */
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
    // The same for calendar access, asked the first time an LNS day goes to the calendar.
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
        AuthState.Checking -> WelcomeScreen(message = null, busy = true, onSignIn = {})
        is AuthState.SignedOut -> WelcomeScreen(message = auth.message, busy = false, onSignIn = viewModel::signIn)
        AuthState.SignedIn -> SignedInApp(viewModel)
    }
}

/** The modules in the bottom bar. */
private enum class Module(val label: String) {
    ROUTINES("Routines"),
    EXPENSES("Expenses"),
    TASKS("Tasks");

    val icon: ImageVector
        get() = when (this) {
            ROUTINES -> LipinIcons.Routines
            EXPENSES -> LipinIcons.Expenses
            TASKS -> LipinIcons.Tasks
        }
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
        /** The page at [index]. A position remembered from an older version can be past the end. */
        fun at(index: Int): Page = entries[index.coerceIn(entries.indices)]

        fun of(module: Module, analytics: Boolean): Page = entries.first { it.module == module && it.isAnalytics == analytics }
    }
}

/**
 * The signed-in app: Routines, Expenses and Tasks in the bottom bar, with the open module's
 * Analytics next to it. Swipe between all six pages, or tap the bar. Others, Movies, Clothes and
 * the forms slide over the pages, which stay as they were underneath.
 */
@Composable
private fun SignedInApp(dayViewModel: RoutineViewModel) {
    val analyticsViewModel = viewModel<AnalyticsViewModel>()
    val expenseViewModel = viewModel<ExpenseViewModel>()
    val taskViewModel = viewModel<TaskViewModel>()
    val wardrobe = viewModel<WardrobeViewModel>()
    val movies = viewModel<MoviesViewModel>()
    val screenTime = viewModel<ScreenTimeViewModel>()
    val pager = rememberPagerState { Page.entries.size }
    val scope = rememberCoroutineScope()
    val currentPage = Page.at(pager.currentPage)
    var showingOthers by rememberSaveable { mutableStateOf(false) }
    var showingMovies by rememberSaveable { mutableStateOf(false) }
    var showingWardrobe by rememberSaveable { mutableStateOf(false) }

    // Every page's messages come up in the same place, over whatever is open.
    val snackbar = remember { SnackbarHostState() }
    listOf(dayViewModel.messages, expenseViewModel.messages, taskViewModel.messages, wardrobe.messages).forEach { messages ->
        LaunchedEffect(messages) { messages.collect { snackbar.showSnackbar(it) } }
    }

    val context = LocalContext.current
    // Read again whenever Others closes, so a change made there shows on the day at once.
    val familyMessage = AppSettings.familyMessage(context)
    val tellFamily: (LocalTime) -> Unit = remember(familyMessage) {
        { time ->
            if (!tellFamilyGroup(context, FamilyMessage.text(familyMessage, time))) scope.launch { snackbar.showSnackbar(FamilyMessage.NOT_INSTALLED) }
        }
    }
    val shareLocation: () -> Unit = remember {
        {
            if (!openFamilyGroup(context)) scope.launch { snackbar.showSnackbar(FamilyMessage.NOT_INSTALLED) }
        }
    }
    dayViewModel.reachedOffice?.let { time ->
        TellFamilyDialog(
            time = time,
            message = FamilyMessage.text(familyMessage, time),
            onTell = {
                dayViewModel.onFamilyAnswered()
                tellFamily(time)
            },
            onDismiss = dayViewModel::onFamilyAnswered,
        )
    }
    AskForNotifications()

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

    // Fetch fresh data when you land on a page, not while it slides past.
    LaunchedEffect(pager.settledPage) {
        val page = Page.at(pager.settledPage)
        when (page.module) {
            Module.ROUTINES -> {
                if (page.isAnalytics) analyticsViewModel.reload()
                screenTime.load()
            }
            Module.EXPENSES -> if (loadedModule != Module.EXPENSES) expenseViewModel.reload()
            Module.TASKS -> if (loadedModule != Module.TASKS) taskViewModel.reload()
        }
        loadedModule = page.module
    }

    // Coming back to Lipin, maybe from allowing Usage access, shows the latest screen time, and the
    // day as the sheet has it now: the widget may have saved a time, or a new day may have begun.
    LifecycleResumeEffect(screenTime) {
        screenTime.load()
        dayViewModel.onAppResumed()
        taskViewModel.onAppResumed()
        onPauseOrDispose {}
    }

    // Movies reads the sheet each time it's opened, so today's entry shows up.
    LaunchedEffect(showingMovies) { if (showingMovies) movies.reload() }

    // Back: from analytics to its module, then from any module to Daily entry.
    BackHandler(enabled = currentPage != Page.DAILY_ENTRY) {
        showPage(if (currentPage.isAnalytics) Page.of(currentPage.module, analytics = false) else Page.DAILY_ENTRY)
    }

    val draft = expenseViewModel.draft
    val expenseData = (expenseViewModel.state as? ExpenseState.Ready)?.data
    val editingExpense = draft != null && expenseData != null
    val clothesDraft = wardrobe.draft
    val picker = movies.picker
    val covered = showingOthers || showingMovies || showingWardrobe || editingExpense || clothesDraft != null || picker != null

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Every page header can open Others.
        val openOthers = remember { { showingOthers = true } }
        CompositionLocalProvider(LocalOpenOthers provides openOthers) {
            // While something covers the pages, a screen reader shouldn't find them.
            Column(Modifier.fillMaxSize().imePadding().then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)) {
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = !covered,
                    key = { it },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) { index ->
                    when (Page.entries[index]) {
                        Page.DAILY_ENTRY -> DayScreen(
                            dayViewModel, wardrobe, movies, screenTime,
                            onOpenWardrobe = { showingWardrobe = true },
                            onTellFamily = tellFamily.takeIf { familyMessage.isNotBlank() },
                            onShareLocation = shareLocation,
                        )
                        Page.ROUTINE_ANALYTICS -> AnalyticsScreen(analyticsViewModel, screenTime)
                        Page.EXPENSE_ENTRIES -> ExpensesScreen(expenseViewModel, ExpenseView.ENTRIES)
                        Page.EXPENSE_ANALYTICS -> ExpensesScreen(expenseViewModel, ExpenseView.ANALYTICS)
                        Page.TASK_DAY -> TasksScreen(taskViewModel, TaskView.DAY)
                        Page.TASK_ANALYTICS -> TasksScreen(taskViewModel, TaskView.ANALYTICS)
                    }
                }
                // The keyboard gets the bar's space while you type.
                if (!isTyping()) {
                    // Routines shows how many of the last 7 days are incomplete.
                    BottomBar(currentPage, unfinishedDays = dayViewModel.incompleteDays.size, onShow = ::showPage)
                }
            }
        }

        SlideOver(showingOthers, covered = showingMovies, onBack = { showingOthers = false }) {
            OthersScreen(snackbar, onOpenMovies = { showingMovies = true }, onClose = { showingOthers = false })
        }
        // Over Others, so going back returns there.
        SlideOver(showingMovies, covered = picker != null, onBack = { showingMovies = false }) {
            MoviesScreen(movies, onClose = { showingMovies = false })
        }
        SlideOver(showingWardrobe, onBack = { showingWardrobe = false }) {
            WardrobeScreen(wardrobe, onClose = { showingWardrobe = false })
        }
        // The forms keep their last contents while they slide away.
        val lastClothes = remember { arrayOfNulls<ClothesDraft>(1) }
        if (clothesDraft != null) lastClothes[0] = clothesDraft
        SlideOver(clothesDraft != null, fromBelow = true, onBack = wardrobe::closeDraft) {
            val options = (dayViewModel.day as? DayState.Ready)?.options.orEmpty()
            val garments = wardrobe.garments.orEmpty()
            val listed = remember(options, garments, wardrobe.history) { listedNames(options, garments, wardrobe.history) }
            lastClothes[0]?.let { ClothesEditor(it, wardrobe, listed) }
        }
        val lastDraft = remember { arrayOfNulls<ExpenseDraft>(1) }
        if (draft != null) lastDraft[0] = draft
        SlideOver(editingExpense, fromBelow = true, onBack = expenseViewModel::closeEditor) {
            val shown = lastDraft[0]
            if (shown != null && expenseData != null) ExpenseEditor(shown, expenseData, expenseViewModel, snackbar)
        }

        // While it slides away it still shows what it had.
        val lastPicker = remember { arrayOfNulls<MoviePicker>(1) }
        if (picker != null) lastPicker[0] = picker
        SlideOver(picker != null, fromBelow = true, onBack = movies::closePicker) {
            lastPicker[0]?.let { MoviePickerScreen(it, movies) }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 78.dp),
        ) { data ->
            Snackbar(data, shape = RoundedCornerShape(16.dp))
        }
    }
}

/** Android asks once whether Lipin may show notifications, if you use the widget: it can only ask about your family that way. */
@Composable
private fun AskForNotifications() {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || AppSettings.askedNotifications(context)) return@LaunchedEffect
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        if (AppSettings.familyMessage(context).isBlank() || !WidgetState.hasWidgets(context)) return@LaunchedEffect
        AppSettings.setAskedNotifications(context)
        ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** A whole screen that slides over the pages. While another one covers it, a screen reader shouldn't find it. */
@Composable
private fun SlideOver(
    visible: Boolean,
    onBack: () -> Unit,
    fromBelow: Boolean = false,
    covered: Boolean = false,
    content: @Composable () -> Unit,
) {
    val ease = tween<IntOffset>(280, easing = FastOutSlowInEasing)
    AnimatedVisibility(
        visible = visible,
        enter = (if (fromBelow) slideInVertically(ease) { it / 3 } else slideInHorizontally(ease) { it / 3 }) + fadeIn(tween(200)),
        exit = (if (fromBelow) slideOutVertically(ease) { it / 3 } else slideOutHorizontally(ease) { it / 3 }) + fadeOut(tween(180)),
    ) {
        BackHandler(enabled = visible, onBack = onBack)
        Surface(
            modifier = Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics {} else Modifier),
            color = MaterialTheme.colorScheme.background,
            content = content,
        )
    }
}

/** Three modules; the open one widens into a band shared with its Analytics. */
@Composable
private fun BottomBar(current: Page, unfinishedDays: Int, onShow: (Page) -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        RowDivider()
        Row(
            modifier = Modifier
                .navigationBarsPadding()
                .fillMaxWidth()
                .height(68.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Module.entries.forEach { module ->
                val open = module == current.module
                val main = Page.of(module, analytics = false)
                val analytics = Page.of(module, analytics = true)
                val width by animateFloatAsState(
                    targetValue = if (open) 2f else 1f,
                    animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                    label = "band",
                )
                val band by animateColorAsState(
                    if (open) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                    label = "band colour",
                )
                Row(Modifier.weight(width).fillMaxHeight().clip(CARD_SHAPE).background(band)) {
                    BarItem(
                        icon = module.icon,
                        label = module.label,
                        selected = current == main,
                        onClick = { onShow(main) },
                        badge = if (module == Module.ROUTINES) unfinishedDays else 0,
                        modifier = Modifier.weight(1f),
                    )
                    val extra = width - 1f
                    if (extra > 0.02f) {
                        BarItem(
                            icon = LipinIcons.Analytics,
                            label = "Analytics",
                            selected = current == analytics,
                            onClick = { onShow(analytics) },
                            modifier = Modifier.weight(extra).graphicsLayer { alpha = extra.coerceIn(0f, 1f) },
                        )
                    }
                }
            }
        }
    }
}

/** One bottom-bar item: an icon (with a count when [badge] > 0) and a label. */
@Composable
private fun BarItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, badge: Int = 0) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) colors.primaryContainer else colors.primaryContainer.copy(alpha = 0f), label = "item")
    val ink by animateColorAsState(if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant, label = "item text")
    val tick = rememberTick()
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(CARD_SHAPE)
            .background(fill)
            .selectable(selected = selected, role = Role.Tab) {
                if (!selected) tick()
                onClick()
            }
            .then(if (badge > 0) Modifier.semantics { contentDescription = "$badge unfinished days" } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(23.dp))
            if (badge > 0) CountDot(badge, Modifier.align(Alignment.TopEnd).offset(x = 11.dp, y = (-5).dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1, softWrap = false)
    }
}

/** How many coloured screens are up: the lock can sit over the sign-in page. */
private var colouredScreens = 0

/** White status-bar icons while any dark, coloured screen is showing. */
@Composable
private fun WhiteStatusBarIcons() {
    val view = LocalView.current
    val dark = MaterialTheme.lipin.isDark
    DisposableEffect(view, dark) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        fun setDarkIcons(on: Boolean) {
            bars?.isAppearanceLightStatusBars = on
            bars?.isAppearanceLightNavigationBars = on
        }
        colouredScreens++
        setDarkIcons(false)
        onDispose {
            colouredScreens--
            if (colouredScreens == 0) setDarkIcons(!dark)
        }
    }
}

/** Lipin's full-screen colour with something in the middle: signing in, and the lock. */
@Composable
fun HeroScreen(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    WhiteStatusBarIcons()
    Box(
        modifier = modifier.fillMaxSize().background(HeroBrush).systemBarsPadding().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** The white button on [HeroScreen]. */
@Composable
fun HeroButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF10161D)),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** A message on [HeroScreen]. */
@Composable
fun HeroNote(text: String) {
    Surface(color = Color.White.copy(alpha = 0.14f), shape = TILE_SHAPE) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(14.dp),
        )
    }
}

@Composable
fun WelcomeScreen(message: String?, busy: Boolean, onSignIn: () -> Unit) {
    HeroScreen {
        Text("❤️", fontSize = 64.sp, lineHeight = 76.sp)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, color = Color.White)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Fill in your day as it happens. Everything goes straight into your Google Sheet.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        if (busy) {
            Box(Modifier.height(54.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
            }
        } else {
            HeroButton("Sign in with Google", onSignIn)
        }
        if (message != null) {
            Spacer(Modifier.height(20.dp))
            HeroNote(message)
        }
    }
}
