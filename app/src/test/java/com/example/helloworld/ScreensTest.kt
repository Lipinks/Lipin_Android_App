package com.example.helloworld

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import com.example.helloworld.SampleData.holdLoading
import com.example.helloworld.SampleData.put
import com.example.helloworld.SampleData.set
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** Fingerprint unlock, turned on. */
private object LockOn : AppLockSettings {
    override val enabled = true
    override fun change(enabled: Boolean, onDone: (String?) -> Unit) = onDone(null)
}

/**
 * Opens the whole signed-in app with [SampleData] and draws each screen, light and dark, into
 * app/build/screens. It fails if a screen can't be shown at all.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
abstract class ScreensTest(private val theme: String) {

    val compose = createAndroidComposeRule<ComponentActivity>()

    /** The plain test activity isn't in the app's manifest, so it's registered here. */
    private val register = object : TestWatcher() {
        override fun starting(description: Description) {
            val app: Application = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            RuntimeEnvironment.setQualifiers(if (theme == "dark") "+night" else "+notnight")
            if (theme == "small") {
                RuntimeEnvironment.setQualifiers("+w360dp-h720dp-320dpi")
                RuntimeEnvironment.setFontScale(1.3f)
            }
            SampleData.writeWardrobe(app)
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(register).around(compose)

    protected lateinit var routine: RoutineViewModel
    protected lateinit var expenses: ExpenseViewModel
    protected lateinit var tasks: TaskViewModel
    protected lateinit var wardrobe: WardrobeViewModel
    protected lateinit var movies: MoviesViewModel
    protected lateinit var screenTime: ScreenTimeViewModel

    @Before
    fun fillWithSampleData() {
        // Android's shared factory keeps the first test's application, and with it that test's clothes.
        val models = ViewModelProvider(compose.activity, ViewModelProvider.AndroidViewModelFactory(compose.activity.application))
        routine = models[RoutineViewModel::class.java].apply {
            set("started", true)
            holdLoading("loadJob") // coming back to the app would read the sheet again
            put("auth", AuthState.SignedIn)
            put("date", SampleData.today)
            put("entry", SampleData.workday)
            put("day", DayState.Ready(SampleData.workday, SampleData.options))
            put("recentDays", SampleData.recentDays)
        }
        models[AnalyticsViewModel::class.java].apply {
            holdLoading("job")
            put("state", AnalyticsState.Ready(SampleData.records))
        }
        screenTime = models[ScreenTimeViewModel::class.java].apply { read = { SampleData.screenTime } }
        expenses = models[ExpenseViewModel::class.java].apply {
            holdLoading("loadJob")
            put("state", ExpenseState.Ready(SampleData.expenses))
        }
        tasks = models[TaskViewModel::class.java].apply {
            holdLoading("loadJob")
            put("state", TaskState.Ready(SampleData.tasks))
            showDate(SampleData.today)
        }
        wardrobe = models[WardrobeViewModel::class.java].apply {
            put("history", SampleData.history)
        }
        movies = models[MoviesViewModel::class.java].apply {
            holdLoading("job")
            tmdb = SampleData.fakeTmdb
            fetchPicture = { url -> SampleData.drawPoster(url) }
        }
    }

    protected fun open() {
        compose.setContent {
            RoutineTheme {
                CompositionLocalProvider(LocalAppLock provides LockOn) { RoutineApp(routine) }
            }
        }
        // The clothes list is read from storage in the background.
        compose.waitUntil(5_000) { wardrobe.garments != null }
        compose.waitForIdle()
    }

    protected fun shoot(name: String) {
        compose.waitForIdle()
        Thread.sleep(150) // photos decode off the main thread
        compose.waitForIdle()
        captureScreenRoboImage("build/screens/$theme/$name.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    /** Waits for [done], letting the app's own short pauses pass too. */
    protected fun until(done: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        done()
    }

    /** Movies is behind the ☰ of every page. */
    protected fun openMovies() {
        compose.onNodeWithContentDescription("Others").performClick()
        compose.waitForIdle()
        tap("Movies")
        compose.waitForIdle()
    }

    protected fun tap(text: String) = compose.onAllNodesWithText(text).onLast().performClick()

    protected fun scroll() {
        compose.onNode(androidx.compose.ui.test.isRoot()).performTouchInput { swipeUp(startY = height * 0.80f, endY = height * 0.28f, durationMillis = 600) }
        compose.waitForIdle()
    }
}

/** Daily entry and its analytics. */
abstract class RoutineScreens(theme: String) : ScreensTest(theme) {

    /** A day of a locked year has the notice on top. The page still scrolls, but nothing on it takes a tap. */
    @Test
    fun aLockedDayCanBeLookedAtButNotChanged() = lockedThrough(SampleData.today.year) {
        assertFalse("today stays open", routine.readOnly)
        val yesterday = SampleData.today.minusDays(1)
        routine.put("date", yesterday)
        assertTrue(routine.readOnly)
        open()
        val notice = "${yesterday.year} is locked. Only today can still be changed."
        compose.onNodeWithText(notice).assertIsDisplayed()
        shoot("22-day-locked")

        val before = routine.entry
        compose.onNodeWithContentDescription("Clear Wake up").performClick()
        compose.waitForIdle()
        assertEquals(before, routine.entry)
        // The tap is answered with the notice in a message, which goes away again.
        until { compose.onAllNodesWithText(notice).fetchSemanticsNodes().size == 2 }
        until { compose.onAllNodesWithText(notice).fetchSemanticsNodes().size == 1 }

        fun nightShows() = runCatching { compose.onNodeWithText("Night").assertIsDisplayed() }.isSuccess
        assertFalse(nightShows())
        repeat(8) { if (!nightShows()) scroll() }
        assertTrue("the page scrolled down to Night", nightShows())
        compose.onNodeWithText(notice).assertIsDisplayed()
        shoot("22-day-locked-2")

        routine.update { it.withText(RoutineField.REMARKS, "Changed") }
        assertEquals(before, routine.entry)
        assertTrue(routine.changedFields.isEmpty())
    }

    /** The same day while its year is open: the tap that the lock stopped goes through. */
    @Test
    fun anOpenDayTakesTheSameTap() {
        routine.put("date", SampleData.today.minusDays(1))
        assertFalse(routine.readOnly)
        open()
        compose.onNodeWithContentDescription("Clear Wake up").performClick()
        compose.waitForIdle()
        assertEquals(null, routine.entry.time(RoutineField.WAKE_UP))
    }

    @Test
    fun dailyEntry() {
        open()
        shoot("01-day")
        repeat(3) { scroll(); shoot("01-day-${it + 2}") }
    }

    /** From 2027 the sheet has one Hobbies column, so its choices stand where Cycling and Book read were. */
    @Test
    fun from2027HobbiesTakeThePlaceOfCyclingAndBook() {
        open()
        compose.onNodeWithText("Cycling").assertIsDisplayed()
        compose.onNodeWithText("Book read").assertIsDisplayed()
        compose.onNodeWithText("Hobbies").assertDoesNotExist()

        routine.put("date", LocalDate.of(2027, 1, 4))
        routine.put("entry", DayEntry().withTime(RoutineField.WAKE_UP, LocalTime.of(7, 10)).withText(RoutineField.HOBBIES, "Reading"))
        routine.put("day", DayState.Ready(DayEntry(), SampleData.options + (RoutineField.HOBBIES to Hobbies.USUAL)))
        compose.waitForIdle()
        compose.onNodeWithText("Hobbies").assertIsDisplayed()
        compose.onNodeWithText("Book read").assertDoesNotExist()
        shoot("01-day-hobbies")
        compose.onNodeWithText("Cycling").performClick()
        compose.waitForIdle()
        assertEquals("Reading, Cycling", routine.entry.text(RoutineField.HOBBIES))
        compose.onNodeWithText("Reading").performClick()
        compose.waitForIdle()
        assertEquals("Cycling", routine.entry.text(RoutineField.HOBBIES))
        assertEquals(listOf(RoutineField.WAKE_UP, RoutineField.HOBBIES), routine.changedFields)
    }

    /** The sand clock beside Sleep is the LNS tick. It has no words of its own. */
    @Test
    fun theSandClockBesideSleepTicksLns() {
        open()
        routine.update { it.withCheck(RoutineField.LNS, false).withTime(RoutineField.SLEEP, null) }
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Remarks"))
        compose.waitForIdle()
        shoot("20-lns-empty")
        compose.onNodeWithContentDescription("LNS").assertIsOff().performClick()
        assertTrue(routine.entry.isChecked(RoutineField.LNS))
        compose.onNodeWithContentDescription("LNS").assertIsOn()
        routine.update { it.withTime(RoutineField.SLEEP, java.time.LocalTime.of(22, 45)) }
        compose.waitForIdle()
        shoot("20-lns-ticked")
        compose.onAllNodesWithText("LNS").assertCountEquals(0)
        val sleep = compose.onNodeWithContentDescription("Sleep, ", substring = true).fetchSemanticsNode().boundsInRoot
        val clock = compose.onNodeWithContentDescription("LNS").fetchSemanticsNode().boundsInRoot
        assertTrue(clock.left >= sleep.right && clock.top < sleep.bottom && clock.bottom > sleep.top)
        compose.onNodeWithContentDescription("LNS").performClick().assertIsOff()
        assertFalse(routine.entry.isChecked(RoutineField.LNS))
    }

    @Test
    fun dailyEntryChanged() {
        open()
        routine.update { it.withTime(RoutineField.SNACKS_TO, java.time.LocalTime.of(16, 55)).withCheck(RoutineField.BOOK, true) }
        shoot("02-day-unsaved")
    }

    @Test
    fun holiday() {
        routine.put("entry", SampleData.holiday)
        routine.put("day", DayState.Ready(SampleData.holiday, SampleData.options))
        routine.put("recentDays", SampleData.recentDays.map { it.copy(filled = it.total) })
        open()
        shoot("03-holiday")
    }

    @Test
    fun loadingAndErrors() {
        routine.put("day", DayState.Loading)
        open()
        shoot("04-loading")
        routine.put("day", DayState.Failed("No internet connection. Check your Wi-Fi or mobile data."))
        shoot("04-failed")
    }

    @Test
    fun routineAnalytics() {
        open()
        tap("Analytics")
        shoot("05-analytics")
        repeat(4) { scroll(); shoot("05-analytics-${it + 2}") }
    }

    /** Asks for "Usage access" first, then lists a week's apps, with arrows to the weeks before. */
    @Test
    fun topAppsOfAWeek() {
        screenTime.read = { ScreenTimeState.NotAllowed }
        open()
        tap("Analytics")
        until { screenTime.state != null }
        compose.onNodeWithText("Allow").performScrollTo().assertIsDisplayed()
        shoot("21-top-apps-ask")

        screenTime.put("state", SampleData.screenTime)
        compose.waitForIdle()
        compose.onNodeWithText("This week").assertIsDisplayed()
        compose.onNodeWithText("Maps", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Next week").assertIsNotEnabled()
        shoot("21-top-apps")
        val earlier = SampleData.screenTime.earlierWeeks
        repeat(earlier) { compose.onNodeWithContentDescription("Previous week").assertIsEnabled().performClick() }
        compose.onNodeWithContentDescription("Previous week").assertIsNotEnabled()
        compose.onNodeWithText(formatRun(SampleData.screenTime.week(earlier))).assertIsDisplayed()
        shoot("21-top-apps-earlier")
        compose.onNodeWithContentDescription("Next week").performClick()
        assertEquals(earlier - 1, screenTime.weeksBack)
        // Another month's charts keep the same week.
        ViewModelProvider(compose.activity)[AnalyticsViewModel::class.java].selectMonth(java.time.YearMonth.of(SampleData.today.year, 6))
        compose.waitForIdle()
        compose.onNodeWithText("Top apps").assertIsDisplayed()

        screenTime.put("state", ScreenTimeState.Ready(ScreenTimeRecord(), SampleData.today, problem = "No internet connection."))
        shoot("21-top-apps-empty")
    }

    /** The last card of Daily entry follows the day that's open, and is left out when there's nothing about that day. */
    @Test
    fun topAppsOfTheOpenDay() {
        open()
        until { screenTime.state != null }
        val form = compose.onAllNodes(hasScrollToIndexAction())[1]
        form.performScrollToNode(hasText("Top apps"))
        repeat(2) { scroll() }
        compose.onNodeWithText(SampleData.today.format(SHORT_DAY)).assertIsDisplayed()
        // Five of the six apps used that day.
        listOf("Microsoft Outlook", "Free Fire", "Chrome", "WhatsApp", "YouTube").forEach { compose.onNodeWithText(it, substring = true).assertIsDisplayed() }
        compose.onNodeWithText("Maps", substring = true).assertDoesNotExist()
        shoot("22-day-top-apps")
        val before = SampleData.today.minusDays(3)
        routine.put("date", before)
        compose.waitForIdle()
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Top apps"))
        compose.onNodeWithText(before.format(SHORT_DAY)).assertExists()
        routine.put("date", SampleData.today.minusDays(40))
        compose.waitForIdle()
        repeat(6) { scroll() }
        compose.onNodeWithText("Remarks", substring = true).assertExists()
        compose.onAllNodesWithText("Top apps").assertCountEquals(0)
    }

    @Test
    fun swipingAChartTurnsThePageAndKeepsTheMonth() {
        open()
        tap("Analytics")
        val analytics = ViewModelProvider(compose.activity)[AnalyticsViewModel::class.java]
        val month = java.time.YearMonth.of(SampleData.today.year, 6)
        analytics.selectMonth(month)
        compose.waitForIdle()
        // Under the top apps, which can push it off a small screen.
        compose.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToNode(hasText("Wake-up time"))
        compose.waitForIdle()
        compose.onNodeWithText("Wake-up time").performTouchInput { swipeRight(startX = 0f, endX = width * 3f, durationMillis = 200) }
        compose.waitForIdle()
        assertEquals(month, analytics.month)
        compose.onNodeWithText("Morning").assertIsDisplayed()
    }
}

/** Expenses, Tasks and everything that opens over the pages. */
abstract class OtherScreens(theme: String) : ScreensTest(theme) {

    /** In a locked year an earlier day's task and expenses can be looked at, not changed. Today's still can. */
    @Test
    fun aLockedYearsTasksAndExpensesCanOnlyBeLookedAt() = lockedThrough(SampleData.today.year) {
        val notice = "${SampleData.today.year} is locked. Only today can still be changed."
        open()
        tap("Tasks")
        compose.waitForIdle()
        assertFalse("today stays open", tasks.readOnly)
        tasks.showDate(SampleData.today.minusDays(1))
        compose.waitForIdle()
        compose.onNodeWithText(notice).assertIsDisplayed()
        shoot("23-tasks-locked")
        val remarks = tasks.draft!!.remarks
        tasks.updateRemarks("Changed")
        assertEquals(remarks, tasks.draft!!.remarks)
        assertFalse(tasks.canSave)
        assertFalse(tasks.canChangeTask)
        assertTrue(tasks.misplacedNoWork.isEmpty())

        tap("Expenses")
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText(notice).fetchSemanticsNodes().isNotEmpty())
        shoot("23-expenses-locked")
        expenses.startEditing(SampleData.expenses.transactions.last { it.date < SampleData.today })
        assertEquals(null, expenses.draft)
        expenses.startAdding()
        assertEquals(SampleData.today, expenses.draft!!.date)
    }

    @Test
    fun expenses() {
        open()
        tap("Expenses")
        shoot("06-expenses")
        scroll()
        shoot("06-expenses-2")
    }

    @Test
    fun expenseEditor() {
        open()
        tap("Expenses")
        expenses.startAdding()
        shoot("07-expense-new")
        scroll()
        shoot("07-expense-new-2")
    }

    @Test
    fun expenseAnalytics() {
        open()
        tap("Expenses")
        compose.waitForIdle()
        tap("Analytics")
        shoot("08-expense-analytics")
        repeat(3) { scroll(); shoot("08-expense-analytics-${it + 2}") }
    }

    @Test
    fun tasks() {
        open()
        tap("Tasks")
        shoot("09-tasks")
        scroll()
        shoot("09-tasks-2")
        tasks.startNewTask()
        shoot("09-tasks-new")
    }

    @Test
    fun noWork() {
        open()
        tap("Tasks")
        compose.waitForIdle()
        val task = tasks.draft!!.selected
        assertEquals(false, tasks.canSave)

        // One tap is enough to save, and the task list is frozen.
        compose.onNodeWithText("No work").performClick()
        compose.waitForIdle()
        assertEquals("No work", tasks.draft!!.remarks)
        assertEquals("No work", tasks.choice!!.name)
        assertEquals(true, tasks.canSave)
        shoot("09-tasks-no-work")
        val chip = compose.onNode(hasText(task!!) and hasClickAction())
        chip.assertIsNotEnabled()
        tasks.selectTask("Onboarding")
        tasks.startNewTask()
        assertEquals("No work", tasks.choice!!.name)

        // Unticked, everything is back as it was.
        compose.onNode(hasText("Tick", substring = true) or hasText("This day goes", substring = true)).performClick()
        compose.waitForIdle()
        assertEquals("", tasks.draft!!.remarks)
        assertEquals(task, tasks.choice!!.name)
        chip.assertIsEnabled()

        // Typing it ticks the box too, and the rest of your text stays.
        tasks.updateRemarks("Sick leave - no work")
        assertEquals("No work", tasks.choice!!.name)
        tasks.setNoWork(false)
        assertEquals("Sick leave - no work", tasks.draft!!.remarks)
        assertEquals(task, tasks.choice!!.name)
        tasks.updateRemarks("Sick leave")
        tasks.setNoWork(true)
        assertEquals("Sick leave", tasks.draft!!.remarks)
        assertEquals("No work", tasks.choice!!.name)

        // An older day shows its box, but its task can't change.
        tasks.showDate(SampleData.today.minusDays(5))
        tasks.setNoWork(true)
        assertEquals(false, tasks.draft!!.noWork)
    }

    @Test
    fun noWorkDaysUnderOtherTasks() {
        val data = SampleData.tasks
        val rows = data.rows.map { if (it.count != null && it.row % 6 == 0) it.copy(remarks = "No work") else it }
        tasks.put("state", TaskState.Ready(TaskData(data.sheetId, rows, data.blocks, data.formats)))
        tasks.showDate(SampleData.today)
        open()
        tap("Tasks")
        shoot("09-tasks-misplaced")
        compose.onNodeWithText("Leave").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<TaskRow>(), tasks.misplacedNoWork)

        // The day after a "No work" day still starts on the last real task, with the box empty.
        val last = data.lastFilledRow!!
        // The sample grows with the date, so on some days its last task is only that one day long.
        val own = data.blocks.last { it.start < last }
        val blocks = data.blocks.filter { it.start < own.start } + own.copy(end = last - 1) + TaskBlock(last, last, "No work", NoWork.COLOR)
        tasks.put("state", TaskState.Ready(TaskData(data.sheetId, data.rows, blocks, data.formats)))
        tasks.showDate(SampleData.today)
        assertEquals(false, tasks.draft!!.noWork)
        assertEquals(own.task, tasks.draft!!.selected)
        tasks.setNoWork(true)
        assertEquals("No work", (tasks.plan as TaskPlan.Continue).name)
        // On that day itself the box is ticked, and it can be unticked.
        tasks.showPreviousDay()
        assertEquals(true, tasks.draft!!.noWork)
        assertEquals(null, tasks.plan)
        tasks.setNoWork(false)
        assertEquals(own.task, tasks.plan!!.name)
        shoot("09-tasks-latest")
    }

    @Test
    fun taskAnalytics() {
        open()
        tap("Tasks")
        compose.waitForIdle()
        tap("Analytics")
        shoot("10-task-analytics")
        scroll()
        shoot("10-task-analytics-2")
    }

    @Test
    fun movies() {
        movies.show(SampleData.movieYear)
        open()
        openMovies()
        // Every title but the home video has a poster in the end.
        until { movies.info(Watched("Mulholland Drive")) != null && movies.info(Watched("Better Call Saul", 5)) != null }
        shoot("18-movies")
        scroll()
        shoot("18-movies-2")
        repeat(2) { compose.onNode(isRoot()).performTouchInput { swipeDown(startY = height * 0.4f, endY = height * 0.85f) } }
        compose.waitForIdle()
        val day = SampleData.today.withDayOfMonth(19).format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale.ENGLISH))
        compose.onNodeWithContentDescription("$day: American Beauty, Mulholland Drive, Better Call Saul").performClick()
        shoot("18-movies-day")
        compose.onAllNodesWithContentDescription("Open Mulholland Drive on IMDb").onLast().performClick() // the first is in the list behind
        val opened = shadowOf(compose.activity.application).nextStartedActivity
        assertEquals("https://www.imdb.com/title/tt106/" to IMDB_APP, opened.dataString to opened.`package`)
        // The wrong one: pick another, and it stays with the title.
        compose.onNodeWithContentDescription("Choose another poster for American Beauty").performClick()
        until { movies.picker?.results != null }
        movies.search("1917")
        until { movies.picker?.results?.singleOrNull()?.name == "1917" }
        compose.onNode(hasText("2019 · Movie") and hasClickAction()).performClick()
        until { movies.info(Watched("American Beauty"))?.name == "1917" }
        assertEquals(null, movies.picker)
    }

    @Test
    fun moviesWithoutAKey() {
        movies.tmdb = null
        movies.show(SampleData.movieYear)
        open()
        openMovies()
        shoot("18-movies-no-key")
    }

    @Test
    fun addingMoviesToADay() {
        movies.show(SampleData.movieYear)
        open()
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Add a movie or show"))
        tap("Add a movie or show")
        compose.waitForIdle()
        fun addAnother() {
            tap("Add another") // no scrolling: it stays clear of the save button
            compose.waitForIdle()
        }
        fun type(text: String) = compose.onNodeWithContentDescription("Movie or show name").performTextInput(text)
        type("the")
        until { movies.picker?.results.orEmpty().isNotEmpty() }
        shoot("19-movie-search")
        compose.onNode(hasText("The Green Mile") and hasClickAction()).performClick()
        until { movies.picker == null }
        assertEquals("The Green Mile", routine.entry.text(RoutineField.MOVIES))
        assertEquals("https://www.imdb.com/title/tt102/", routine.entry.movies.single().link)

        // A show starts at the season you were on, and asks for the episodes.
        shoot("19-movie-first")
        addAnother()
        type("saul")
        until { movies.picker?.results.orEmpty().isNotEmpty() }
        compose.onNode(hasText("Better Call Saul") and hasClickAction()).performClick()
        until { movies.picker?.show != null }
        assertEquals(5, movies.picker?.show?.season)
        compose.onNodeWithContentDescription("Season 6").performClick()
        compose.onNodeWithContentDescription("Episode 2").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Episode 4").performScrollTo().performClick()
        shoot("19-movie-season")
        tap("Add to the day")
        compose.waitForIdle()
        assertEquals("The Green Mile, Better Call Saul S06E02-E04", routine.entry.text(RoutineField.MOVIES))

        // Something TMDB doesn't have, typed in small letters.
        addAnother()
        type("home video")
        until { movies.picker?.results != null }
        shoot("19-movie-typed")
        tap("Add \"home video\" as typed")
        compose.waitForIdle()
        assertEquals(listOf("The Green Mile", "Better Call Saul", "Home video"), routine.entry.movies.map { it.title })
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Add another"))
        shoot("19-movie-list")
        // A title added as typed has no page there.
        compose.onNodeWithContentDescription("Open The Green Mile on IMDb").performClick()
        assertEquals("https://www.imdb.com/title/tt102/", shadowOf(compose.activity.application).nextStartedActivity.dataString)
        compose.onNodeWithContentDescription("Open Home video on IMDb").assertDoesNotExist()

        // Change the show's episodes, then take the movie out.
        compose.onNode(hasText("Better Call Saul") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Episode 7").performScrollTo().performClick()
        tap("Done")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Remove The Green Mile").performClick()
        compose.waitForIdle()
        assertEquals("Better Call Saul S06E07, Home video", routine.entry.text(RoutineField.MOVIES))
        assertEquals(listOf("https://www.imdb.com/title/tt3032476/", null), routine.entry.movies.map { it.link })
    }

    /** The question that comes up right after Office in is saved. */
    @Test
    fun tellFamily() {
        val question = "Tell your family group you've reached?"
        open()
        compose.onNodeWithText(question).assertDoesNotExist()
        routine.put("reachedOffice", LocalTime.of(9, 42))
        compose.waitForIdle()
        compose.onNodeWithText("Reached office, 9:42 AM 👍").assertIsDisplayed()
        shoot("23-tell-family")
        tap("Not now")
        compose.waitForIdle()
        compose.onNodeWithText(question).assertDoesNotExist()

        // In your own words, from Others. Arattai isn't on this phone, so Lipin says so.
        writeFamilyMessage("Reached at {time}")
        shoot("23-family-message")
        val link = compose.onNodeWithContentDescription("Family group's invite link").performScrollTo()
        link.performTextReplacement("Family")
        compose.onNodeWithText("That isn't an Arattai link.").performScrollTo().assertIsDisplayed()
        shoot("24-family-link")
        link.performTextReplacement("https://aratt.ai/join/AbC")
        compose.waitForIdle()
        compose.onNodeWithText("That isn't an Arattai link.").assertDoesNotExist()
        assertEquals("https://aratt.ai/join/AbC", AppSettings.familyGroupLink(compose.activity))
        shadowOf(compose.activity.application).checkActivities(true)
        routine.put("reachedOffice", LocalTime.of(9, 42))
        compose.waitForIdle()
        compose.onNodeWithText("Reached at 9:42 AM").assertIsDisplayed()
        tap("Tell family")
        compose.waitForIdle()
        compose.onNodeWithText(FamilyMessage.NOT_INSTALLED).assertIsDisplayed()
        assertEquals(null, routine.reachedOffice)
    }

    private fun writeFamilyMessage(text: String) {
        compose.onNodeWithContentDescription("Others").performClick()
        compose.onNodeWithContentDescription("Message when you reach office").performScrollTo().performTextReplacement(text)
        compose.waitForIdle()
    }

    /** The button to the right of today's Office in, there only once that's filled in. */
    @Test
    fun tellFamilyButton() {
        fun button() = compose.onNodeWithText("Tell family")
        assumeFalse("There's no Office in at the weekend", DayEntry.isWeekend(SampleData.today))
        open()
        // The pages can be scrolled to as well; the day's own list is inside them.
        compose.onAllNodes(hasScrollToIndexAction() and hasAnyDescendant(hasText("Morning"))).onLast().performScrollToNode(hasText("Going to office"))
        button().assertIsDisplayed()
        shoot("23-tell-family-button")

        // Until Office in is filled the same button shares your location.
        fun tile(label: String) = compose.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val told = tile("Tell family")
        compose.onNodeWithContentDescription("Clear Office in").performClick()
        compose.waitForIdle()
        button().assertDoesNotExist()
        assertEquals(told, tile("Share location"))
        shoot("23-tell-family-empty")
        compose.onNodeWithText("Share location").performClick()
        compose.waitForIdle()
        compose.onNodeWithText(FamilyMessage.NOT_INSTALLED).assertIsDisplayed() // Arattai isn't on this phone
        routine.put("entry", SampleData.workday)
        compose.waitForIdle()
        val field = compose.onNodeWithContentDescription("Office in, 9:42 AM. Tap to change").fetchSemanticsNode().boundsInRoot
        assertTrue("$told isn't right of $field", told.left >= field.right && told.center.y in field.top..field.bottom)
        assertEquals(field.height, told.height, 2f)
        button().performClick()
        assertEquals(SampleData.today, routine.familyToldOn)
        val opened = shadowOf(compose.activity.application).nextStartedActivity
        assertEquals(ARATTAI_APP, opened.`package`)
        assertEquals(FamilyMessage.text(FamilyMessage.DEFAULT, SampleData.workday.time(RoutineField.OFFICE_IN)!!), opened.getStringExtra(Intent.EXTRA_TEXT))

        // Not for another day.
        routine.put("date", SampleData.today.minusDays(1))
        compose.waitForIdle()
        button().assertDoesNotExist()
        routine.put("date", SampleData.today)

        // An empty message turns it off as soon as you're back from Others.
        writeFamilyMessage("")
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        button().assertDoesNotExist()
    }

    /** On the way home: beside today's Office out, once that's filled in. */
    @Test
    fun shareLocationOnTheWayHome() {
        assumeFalse("There's no Office out at the weekend", DayEntry.isWeekend(SampleData.today))
        val location = hasText("Share location") and hasClickAction()
        val left = SampleData.workday.withTime(RoutineField.OFFICE_OUT, LocalTime.of(19, 40))
        open()
        routine.put("entry", SampleData.workday.withTime(RoutineField.OFFICE_OUT, null))
        compose.waitForIdle()
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Leaving office"))
        compose.onNode(location).assertDoesNotExist()
        routine.put("entry", left)
        compose.waitForIdle()
        compose.onNode(location).assertIsDisplayed()
        val field = compose.onNodeWithContentDescription("Office out, 7:40 PM. Tap to change").fetchSemanticsNode().boundsInRoot
        val tile = compose.onNode(location).fetchSemanticsNode().boundsInRoot
        assertTrue("$tile isn't right of $field", tile.left >= field.right && tile.center.y in field.top..field.bottom)
        shoot("24-share-location-home")

        // Not on another day.
        routine.put("date", SampleData.today.minusDays(1))
        compose.waitForIdle()
        compose.onNode(location).assertDoesNotExist()
    }

    /** A purchase date typed in the sheet from before the calendar begins used to close the app. */
    @Test
    fun aDateOutsideTheCalendarOpensItWithNothingPicked() {
        var picked: LocalDate? = null
        var closed = false
        compose.setContent {
            RoutineTheme {
                CalendarDialog(
                    current = LocalDate.of(2009, 8, 14),
                    onDismiss = { closed = true },
                    onPick = { picked = it },
                    confirmLabel = "OK",
                    days = LocalDate.of(2010, 1, 1)..LocalDate.of(2026, 12, 31),
                )
            }
        }
        compose.waitForIdle()
        tap("OK")
        compose.waitForIdle()
        assertTrue(closed)
        assertEquals(null, picked)
    }

    @Test
    fun others() {
        open()
        // Only the three modules, and the open one's Analytics, are in the bar.
        compose.onAllNodes(isSelectable() and hasClickAction() and hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))).fetchSemanticsNodes()
            .flatMap { node -> node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } }
            .let { labels -> assertEquals(listOf("Routines", "Analytics", "Expenses", "Tasks"), labels.filter { it.length > 3 }) }
        compose.onNodeWithContentDescription("Others").performClick()
        shoot("11-others")
        // Movies opens over it, and going back returns there and then to the day.
        tap("Movies")
        compose.waitForIdle()
        compose.onNodeWithText("Movies").assertIsDisplayed()
        compose.onNodeWithText("Fingerprint unlock").assertDoesNotExist() // covered
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Fingerprint unlock").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Fingerprint unlock").assertDoesNotExist()
    }

    @Test
    fun clothes() {
        open()
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Manage")) // [0] is the pager
        compose.onNode(hasText("Manage") and hasClickAction()).performClick()
        shoot("12-clothes")
        scroll()
        shoot("12-clothes-2")
    }

    @Test
    fun clothesForm() {
        open()
        wardrobe.startAdding()
        shoot("15-clothes-new")
        repeat(2) { scroll(); shoot("15-clothes-new-${it + 2}") }
        wardrobe.closeDraft()
        compose.waitForIdle()
        wardrobe.startEditing(wardrobe.garments.orEmpty().first())
        shoot("16-clothes-edit")
        repeat(2) { scroll(); shoot("16-clothes-edit-${it + 2}") }
    }

    @Test
    fun chooseQueue() {
        open()
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Manage"))
        compose.onNode(hasText("Manage") and hasClickAction()).performClick()
        compose.waitForIdle()
        val first = wardrobe.garments.orEmpty().first()
        tap("Choose")
        compose.waitForIdle()
        shoot("17-queue")
        compose.onNodeWithContentDescription(first.name).performClick()
        compose.waitUntil(5_000) { !wardrobe.garments.orEmpty().first().inQueue }
        assertEquals(false, wardrobe.queue(GarmentKind.SHIRT).any { it.garment.id == first.id })
        compose.onNodeWithContentDescription("Done").performClick()
        shoot("17-queue-done")
    }

    @Test
    fun signInAndLock() {
        compose.setContent {
            RoutineTheme { WelcomeScreen(message = null, busy = false, onSignIn = {}) }
        }
        shoot("13-welcome")
    }

    @Test
    fun lock() {
        compose.setContent {
            RoutineTheme { LockScreen(message = null, canSkip = false, onUnlock = {}, onSkip = {}) }
        }
        shoot("14-lock")
    }
}

// Separate classes, so they're drawn at the same time. "small" is a narrow phone with large text.
class LightRoutineScreensTest : RoutineScreens("light")

class DarkRoutineScreensTest : RoutineScreens("dark")

class LightOtherScreensTest : OtherScreens("light")

class DarkOtherScreensTest : OtherScreens("dark")

class SmallRoutineScreensTest : RoutineScreens("small")

class SmallOtherScreensTest : OtherScreens("small")
