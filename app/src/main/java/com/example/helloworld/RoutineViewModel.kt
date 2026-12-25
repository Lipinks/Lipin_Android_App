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

    /** Set when Google needs you to choose an account or allow access. The screen opens it. */
    var consentRequest by mutableStateOf<PendingIntent?>(null)
        private set

    /** Set when Google needs you to allow calendar access. The screen opens it. */
    var calendarConsent by mutableStateOf<PendingIntent?>(null)
        private set

    /** The happy-day change waiting for calendar access: the date, and whether it's happy now. */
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

    /** Days among the 7 before today whose progress isn't full, oldest first. */
    var incompleteDays by mutableStateOf<List<IncompleteDay>>(emptyList())
        private set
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

    fun update(change: (DayEntry) -> DayEntry) {
        entry = change(entry)
    }

    fun showPreviousDay() = openDate(date.minusDays(1))
    fun showNextDay() = openDate(date.plusDays(1))
    fun showDate(newDate: LocalDate) = openDate(newDate)
    fun refresh() {
        checkRecentDays(force = true)
        loadDay()
    }

    private fun openDate(newDate: LocalDate) {
        date = SheetConfig.clamp(newDate)
        loadDay()
    }

    private fun loadDay() {
        checkRecentDays()
        val forDate = date
        loadJob?.cancel()
        day = DayState.Loading
        loadJob = viewModelScope.launch {
            try {
                val token = accessToken()
                if (token == null) {
                    auth = AuthState.SignedOut("Please sign in again.")
                    return@launch
                }
                val loaded = RoutineRepository(SheetsApi(token)).load(forDate)
                if (loaded == null) {
                    day = DayState.Missing
                } else {
                    entry = loaded.entry
                    day = DayState.Ready(loaded.entry, loaded.options)
                    updateWidget(forDate, loaded.entry)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                day = DayState.Failed(describe(e))
            }
        }
    }

    fun save() {
        val ready = day as? DayState.Ready ?: return
        val changes = entry.changedFrom(ready.original)
        if (changes.isEmpty() || saving) return
        val toSave = entry
        val forDate = date
        saving = true
        viewModelScope.launch {
            try {
                val token = accessToken()
                if (token == null) {
                    messageChannel.send("Google needs you to sign in again. Nothing was saved.")
                    auth = AuthState.SignedOut("Please sign in again. Your last changes weren't saved.")
                    return@launch
                }
                RoutineRepository(SheetsApi(token)).save(forDate, toSave, changes)
                if (date == forDate) day = ready.copy(original = toSave)
                updateWidget(forDate, toSave)
                // Saving one of the last 7 days may complete it.
                if (forDate in recentWindow) {
                    recentEntries = recentEntries + (forDate to toSave)
                    incompleteDays = RecentDays.incomplete(recentEntries, recentWindow, recentGames)
                }
                val count = changes.size
                messageChannel.send("Saved $count change${if (count == 1) "" else "s"} to your sheet ✓")
                // Ticking or unticking 😃 Happy day adds or removes its event in Hollywood movie day,
                // and changes the widget's "Days without 😃" bar.
                if (RoutineField.HAPPY in changes) {
                    refreshWidgetStreak()
                    syncCalendar(forDate, toSave.isChecked(RoutineField.HAPPY))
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
    private suspend fun syncCalendar(date: LocalDate, happy: Boolean) {
        try {
            val result = googleAuth.client.authorize(googleAuth.calendarRequest).await()
            val token = result.accessToken
            if (result.hasResolution() || token == null) {
                val consent = result.pendingIntent
                    ?: throw IllegalStateException("Google didn't offer calendar access. Try saving the day again.")
                pendingCalendarSync = date to happy
                calendarConsent = consent
                return
            }
            updateCalendar(token, date, happy)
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

    private suspend fun updateCalendar(token: String, date: LocalDate, happy: Boolean) {
        when (HappyDayCalendar(CalendarApi(token)).sync(date, happy)) {
            CalendarChange.ADDED -> messageChannel.send("${CalendarConfig.EVENT_TITLE} added to ${CalendarConfig.CALENDAR_NAME} ✓")
            CalendarChange.REMOVED -> messageChannel.send("${CalendarConfig.EVENT_TITLE} removed from ${CalendarConfig.CALENDAR_NAME}")
            CalendarChange.ALREADY_THERE, CalendarChange.NOTHING_TO_REMOVE -> Unit
        }
    }

    /**
     * Reads the 7 days before today to find incomplete ones. Skipped when that window was already
     * read (it moves on at 4 AM), unless [force] (the refresh button).
     */
    private fun checkRecentDays(force: Boolean = false) {
        val window = RecentDays.window(SheetConfig.logicalDate())
        if (!force && window == requestedWindow) return
        requestedWindow = window
        recentJob?.cancel()
        recentJob = viewModelScope.launch {
            try {
                val token = accessToken() ?: return@launch
                val repository = RoutineRepository(SheetsApi(token))
                val entries = repository.loadEntries(window)
                val games = repository.loadGames()
                recentWindow = window
                recentEntries = entries
                recentGames = games
                incompleteDays = RecentDays.incomplete(entries, window, games)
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

    /** Asks the widget to re-read the year's 😃 column, in the background. */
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
        friendlyMessage(e, getApplication<Application>().packageName)
}
