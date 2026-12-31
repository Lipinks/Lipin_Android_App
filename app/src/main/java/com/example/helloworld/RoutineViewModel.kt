package com.example.helloworld

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.LocalTime

sealed interface AuthState {
    data object Checking : AuthState
    data class SignedOut(val message: String? = null) : AuthState
    data object SignedIn : AuthState
}

sealed interface DayState {
    data object Loading : DayState
    /** The sheet has no row for the date. */
    data object Missing : DayState
    data class Failed(val message: String) : DayState
    /** [original] is what the sheet holds; edits live in [RoutineViewModel.entry]. */
    data class Ready(val original: DayEntry, val options: Map<RoutineField, List<String>>) : DayState
}

/**
 * Signs in to Google, loads a day's row, keeps your edits and saves them.
 * A ViewModel survives screen rotation, so nothing is lost or loaded twice.
 */
class RoutineViewModel(application: Application) : AndroidViewModel(application) {

    var auth by mutableStateOf<AuthState>(AuthState.Checking)
        private set

    var date by mutableStateOf(SheetConfig.logicalToday())
        private set

    var day by mutableStateOf<DayState>(DayState.Loading)
        private set

    /** The values on screen, including unsaved edits. */
    var entry by mutableStateOf(DayEntry())
        private set

    var saving by mutableStateOf(false)
        private set

    /** The day on screen is being checked against the sheet. */
    var refreshing by mutableStateOf(false)
        private set

    /** Set when Google needs you to choose an account or allow access. The screen opens it. */
    var consentRequest by mutableStateOf<PendingIntent?>(null)
        private set

    /** Set when Google needs you to allow calendar access. The screen opens it. */
    var calendarConsent by mutableStateOf<PendingIntent?>(null)
        private set

    /** Today's Office in, just saved, while Lipin asks whether to tell your family. */
    var reachedOffice by mutableStateOf<LocalTime?>(null)
        private set

    fun onFamilyAnswered() {
        reachedOffice = null
    }

    /** The day "Tell family" was tapped before saving, so saving it doesn't ask the same again. */
    internal var familyToldOn: LocalDate? = null
        private set

    fun onFamilyTold(date: LocalDate) {
        familyToldOn = date
    }

    /** The LNS change waiting for calendar access: the date, and whether it's ticked now. */
    private var pendingCalendarSync: Pair<LocalDate, Boolean>? = null

    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** Short messages for the snackbar, such as "Saved". */
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    /** Fields edited but not saved yet. */
    val changedFields: List<RoutineField>
        get() = (day as? DayState.Ready)?.let { entry.changedFrom(it.original) }.orEmpty()

    private val googleAuth = GoogleAuth(application)

    private var started = false
    private var loadJob: Job? = null
    private var loadCount = 0

    /** Days opened since the app started, shown straight away while the sheet is checked again. */
    private val openedDays = mutableMapOf<LocalDate, DayState.Ready>()

    /** The 7 days before today and today itself, with how complete each one is, oldest first. */
    var recentDays by mutableStateOf<List<DayProgress>>(emptyList())
        private set

    /** Days among the 7 before today with something still missing, oldest first. A locked day can't be filled in, so it isn't one. */
    val incompleteDays: List<DayProgress>
        get() = recentDays.filter { !it.isComplete && it.date.isBefore(SheetConfig.logicalToday()) && !YearLock.isReadOnly(it.date) }

    private var recentWindow: List<LocalDate> = emptyList()
    private var recentEntries: Map<LocalDate, DayEntry> = emptyMap()
    /** The Game dropdown's choices: anything else typed there is a holiday's reason. */
    private var recentGames: List<String> = emptyList()
    /** The window being fetched or already fetched, so moving between days doesn't fetch again. */
    private var requestedWindow: List<LocalDate>? = null
    private var recentJob: Job? = null

    /** On first launch, goes straight in if you already allowed access, otherwise shows Sign in. */
    fun startOnce() {
        if (started) return
        started = true
        ScreenTimeWorker.schedule(getApplication())
        if (AppSettings.wasSignedIn(getApplication())) {
            // You were signed in last time, so open the day straight away. If Google wants you to
            // sign in again, loading the day finds out.
            auth = AuthState.SignedIn
            loadDay()
            return
        }
        viewModelScope.launch {
            try {
                if (accessToken() != null) {
                    auth = AuthState.SignedIn
                    loadDay()
                } else {
                    auth = AuthState.SignedOut()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                auth = AuthState.SignedOut(describe(e))
            }
        }
    }

    fun signIn() {
        auth = AuthState.Checking
        viewModelScope.launch {
            try {
                val result = googleAuth.client.authorize(googleAuth.request).await()
                if (result.hasResolution()) {
                    consentRequest = result.pendingIntent
                } else {
                    auth = AuthState.SignedIn
                    loadDay()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                auth = AuthState.SignedOut(describe(e))
            }
        }
    }

    fun onConsentLaunched() {
        consentRequest = null
    }

    fun onConsentResult(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            auth = AuthState.SignedOut("Sign-in was cancelled.")
            return
        }
        try {
            val result = googleAuth.client.getAuthorizationResultFromIntent(data)
            if (result.accessToken == null) {
                auth = AuthState.SignedOut("Google didn't grant access. Please try again.")
            } else {
                auth = AuthState.SignedIn
                loadDay()
            }
        } catch (e: ApiException) {
            auth = AuthState.SignedOut(describe(e))
        }
    }

    /** The open day can only be viewed: its year is locked. */
    val readOnly: Boolean get() = YearLock.isReadOnly(date)

    fun update(change: (DayEntry) -> DayEntry) {
        if (readOnly) return sayLocked()
        entry = change(entry)
    }

    private val lockNotice = LockNotice { messageChannel.trySend(it) }

    /** Says why nothing happens when a locked day is tapped. */
    fun sayLocked() = lockNotice.say(date.year)

    /** The day the app took for today when it last looked, to notice when another one has begun. */
    private var today = SheetConfig.logicalToday()

    /**
     * You're back in the app. The day on screen is checked against the sheet again, since a time
     * may have come from the widget meanwhile. If you left it on today and a new day has begun, the
     * new day opens, unless there are unsaved changes: those keep the day where it is.
     */
    fun onAppResumed() {
        if (auth != AuthState.SignedIn || saving || loadJob?.isActive == true) return
        val now = SheetConfig.logicalToday()
        val wasOnToday = date == today
        today = now
        if (wasOnToday && date != now && changedFields.isEmpty()) openDate(now) else loadDay()
    }

    fun showPreviousDay() = openDate(date.minusDays(1))
    fun showNextDay() = openDate(date.plusDays(1))
    fun showDate(newDate: LocalDate) = openDate(newDate)
    fun refresh() {
        checkRecentDays(force = true)
        // Back to what the sheet had; the screen asks first when there are unsaved changes.
        (day as? DayState.Ready)?.let { entry = it.original }
        loadDay()
    }

    private fun openDate(newDate: LocalDate) {
        date = SheetConfig.clamp(newDate)
        val known = openedDays[date] ?: recentDay(date)
        if (known != null) entry = known.original
        day = known ?: DayState.Loading
        loadDay()
    }

    /** [date] from the days read for the strip, with the dropdown choices of a day already opened. */
    private fun recentDay(date: LocalDate): DayState.Ready? {
        val entry = recentEntries[date] ?: return null
        val options = openedDays.values.lastOrNull()?.options ?: return null
        // Weekends and holidays often have no dropdown in Game.
        val games = options[RoutineField.GAME].orEmpty().ifEmpty { recentGames }
        return DayState.Ready(entry, options + (RoutineField.GAME to games))
    }

    /** Reads the open day from the sheet. A day that's already showing stays while it's checked. */
    private fun loadDay() {
        checkRecentDays()
        val forDate = date
        loadJob?.cancel()
        if (day !is DayState.Ready) day = DayState.Loading
        refreshing = true
        val load = ++loadCount
        loadJob = viewModelScope.launch {
            try {
                val token = accessToken()
                if (token == null) {
                    AppSettings.setSignedIn(getApplication(), false)
                    auth = AuthState.SignedOut("Please sign in again.")
                    return@launch
                }
                AppSettings.setSignedIn(getApplication(), true)
                val loaded = RoutineRepository(SheetsApi(token)).load(forDate)
                if (loaded == null) {
                    openedDays -= forDate
                    day = DayState.Missing
                } else {
                    val showing = day as? DayState.Ready
                    // Anything you changed while it was loading stays on top of the sheet's values.
                    entry = if (showing != null) entry.rebasedOn(showing.original, loaded.entry) else loaded.entry
                    showDay(forDate, DayState.Ready(loaded.entry, loaded.options))
                    updateWidget(forDate, loaded.entry)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (day is DayState.Ready) messageChannel.send("Couldn't check the sheet. ${describe(e)}") else day = DayState.Failed(describe(e))
            } finally {
                // A newer load may have taken over; that one ends the spinner.
                if (load == loadCount) refreshing = false
            }
        }
    }

    /** What the sheet has for [forDate] now: on screen, kept for next time, and in the strip. */
    private fun showDay(forDate: LocalDate, ready: DayState.Ready) {
        openedDays[forDate] = ready
        if (date == forDate) day = ready
        if (forDate in recentWindow) {
            recentEntries = recentEntries + (forDate to ready.original)
            recentDays = RecentDays.progress(recentEntries, recentWindow, recentGames)
        }
    }

    fun save() {
        val ready = day as? DayState.Ready ?: return
        val changes = entry.changedFrom(ready.original)
        if (changes.isEmpty() || saving) return
        val toSave = entry
        val forDate = date
        // A check that started before this save would bring the old values back.
        loadJob?.cancel()
        refreshing = false
        saving = true
        viewModelScope.launch {
            try {
                val token = accessToken()
                if (token == null) {
                    messageChannel.send("Google needs you to sign in again. Nothing was saved.")
                    AppSettings.setSignedIn(getApplication(), false)
                    auth = AuthState.SignedOut("Please sign in again. Your last changes weren't saved.")
                    return@launch
                }
                RoutineRepository(SheetsApi(token)).save(forDate, toSave, changes)
                // Saving one of the last 7 days may complete it.
                showDay(forDate, ready.copy(original = toSave))
                updateWidget(forDate, toSave)
                val count = changes.size
                messageChannel.send("Saved $count change${if (count == 1) "" else "s"} to your sheet ✓")
                val officeIn = toSave.time(RoutineField.OFFICE_IN)
                if (FamilyMessage.isNews(forDate, SheetConfig.logicalDate(), before = ready.original.time(RoutineField.OFFICE_IN), after = officeIn) &&
                    AppSettings.familyMessage(getApplication()).isNotBlank() && familyToldOn != forDate
                ) {
                    reachedOffice = officeIn
                }
                // Ticking or unticking ⏳ LNS adds or removes its event in Hollywood movie day,
                // and changes the widget's "Days without ⏳" bar.
                if (RoutineField.LNS in changes) {
                    refreshWidgetStreak()
                    syncCalendar(forDate, toSave.isChecked(RoutineField.LNS))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Not saved. ${describe(e)}")
            } finally {
                saving = false
            }
        }
    }

    /** Updates the calendar for [date], first asking for calendar access if Google needs that. */
    private suspend fun syncCalendar(date: LocalDate, lns: Boolean) {
        try {
            val result = googleAuth.client.authorize(googleAuth.calendarRequest).await()
            val token = result.accessToken
            if (result.hasResolution() || token == null) {
                val consent = result.pendingIntent
                    ?: throw IllegalStateException("Google didn't offer calendar access. Try saving the day again.")
                pendingCalendarSync = date to lns
                calendarConsent = consent
                return
            }
            updateCalendar(token, date, lns)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messageChannel.send("Saved to your sheet, but ${CalendarConfig.CALENDAR_NAME} wasn't updated. ${calendarProblem(e)}")
        }
    }

    fun onCalendarConsentLaunched() {
        calendarConsent = null
    }

    fun onCalendarConsentResult(resultCode: Int, data: Intent?) {
        val pending = pendingCalendarSync ?: return
        pendingCalendarSync = null
        viewModelScope.launch {
            try {
                if (resultCode != Activity.RESULT_OK || data == null) {
                    messageChannel.send(
                        "Calendar access wasn't allowed, so ${CalendarConfig.CALENDAR_NAME} wasn't updated. " +
                            "Your sheet is saved."
                    )
                    return@launch
                }
                val token = googleAuth.client.getAuthorizationResultFromIntent(data).accessToken
                    ?: throw IllegalStateException("Google didn't return calendar access.")
                updateCalendar(token, pending.first, pending.second)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Saved to your sheet, but ${CalendarConfig.CALENDAR_NAME} wasn't updated. ${calendarProblem(e)}")
            }
        }
    }

    private suspend fun updateCalendar(token: String, date: LocalDate, lns: Boolean) {
        when (LnsCalendar(CalendarApi(token)).sync(date, lns)) {
            CalendarChange.ADDED -> messageChannel.send("${CalendarConfig.EVENT_TITLE} added to ${CalendarConfig.CALENDAR_NAME} ✓")
            CalendarChange.REMOVED -> messageChannel.send("${CalendarConfig.EVENT_TITLE} removed from ${CalendarConfig.CALENDAR_NAME}")
            CalendarChange.ALREADY_THERE, CalendarChange.NOTHING_TO_REMOVE -> Unit
        }
    }

    /**
     * Reads today and the 7 days before it to see how complete each is. Skipped when that window
     * was already read (it moves on at 4 AM), unless [force] (the refresh button).
     */
    private fun checkRecentDays(force: Boolean = false) {
        val today = SheetConfig.logicalDate()
        val window = RecentDays.window(today) + listOf(today).filter { SheetConfig.isInRange(it) }
        if (!force && window == requestedWindow) return
        requestedWindow = window
        recentJob?.cancel()
        recentJob = viewModelScope.launch {
            try {
                val token = accessToken() ?: return@launch
                val repository = RoutineRepository(SheetsApi(token))
                val entries = repository.loadEntries(window)
                // Without this year's tab (early January, before it's added) the older days still show.
                val games = try {
                    repository.loadGames(today.year)
                } catch (e: SheetsApiException) {
                    if (e.isMissingTab) emptyList() else throw e
                }
                recentWindow = window
                recentEntries = entries
                recentGames = games
                recentDays = RecentDays.progress(entries, window, games)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The marker is extra: keep the last one, and try again on the next day change.
                requestedWindow = null
            }
        }
    }

    /** Shows today's widget times (wake up, office, lunch, snacks, sleep) on the home-screen widget too. */
    private suspend fun updateWidget(forDate: LocalDate, shown: DayEntry) {
        if (forDate != SheetConfig.logicalDate()) return
        try {
            WidgetState.showDay(getApplication(), forDate, WidgetState.FIELDS.associateWith { shown.time(it) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The widget is optional; a failure here must never affect saving.
        }
    }

    /** Asks the widget to re-read the year's ⏳ column, in the background. */
    private fun refreshWidgetStreak() {
        val today = SheetConfig.logicalDate()
        if (!SheetConfig.isInRange(today)) return
        try {
            LogTimeWorker.enqueueRefresh(getApplication(), today)
        } catch (e: Exception) {
            // The widget is optional; a failure here must never affect saving.
        }
    }

    /** Returns a fresh access token, or null if Google needs you to sign in again. */
    private suspend fun accessToken(): String? = googleAuth.accessToken()

    private fun describe(e: Exception): String =
        friendlyMessage(e, getApplication<Application>().packageName, tabName = SheetConfig.tabName(date.year))
}
