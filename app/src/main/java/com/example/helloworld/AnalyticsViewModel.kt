package com.example.helloworld

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

sealed interface AnalyticsState {
    data object Loading : AnalyticsState
    data class Failed(val message: String) : AnalyticsState
    data class Ready(val records: List<DayRecord>) : AnalyticsState
}

/** Loads the whole 2026 tab for the Analytics screen and remembers the chosen month. */
class AnalyticsViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf<AnalyticsState>(AnalyticsState.Loading)
        private set

    var month by mutableStateOf(YearMonth.from(SheetConfig.logicalToday()))
        private set

    /** True while fresh data is being fetched over already-shown data. */
    var refreshing by mutableStateOf(false)
        private set

    /** A failed refresh while older data is still on screen. */
    var error by mutableStateOf<String?>(null)
        private set

    /** Today's most used apps, or null until they've been read. */
    var screenTime by mutableStateOf<ScreenTimeState?>(null)
        private set

    /** Reads them from the phone. Tests give their own. */
    internal var readScreenTime: () -> ScreenTimeState = {
        val log = UsageLog(application)
        if (!log.allowed) {
            ScreenTimeState.NotAllowed
        } else {
            val today = LocalDate.now()
            ScreenTimeState.Ready(
                // From yesterday, so an app that was open at midnight counts.
                apps = log.topApps(log.events(today.minusDays(1)), today),
                savedUntil = AppSettings.screenTimeSavedUntil(application),
                problem = AppSettings.screenTimeProblem(application),
            )
        }
    }

    private val googleAuth = GoogleAuth(application)
    private var job: Job? = null

    fun selectMonth(newMonth: YearMonth) {
        month = newMonth
    }

    /** Fetches the latest data. Called each time you land on the Analytics tab, so new entries show up. */
    fun reload() {
        loadScreenTime()
        if (job?.isActive == true) return
        refreshing = true
        job = viewModelScope.launch {
            try {
                val token = googleAuth.accessToken() ?: throw SignInNeededException()
                val records = RoutineRepository(SheetsApi(token)).loadYear()
                state = AnalyticsState.Ready(records)
                error = null
                showStreakOnWidget(records)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = friendlyMessage(e, getApplication<Application>().packageName)
                if (state is AnalyticsState.Ready) error = message else state = AnalyticsState.Failed(message)
            } finally {
                refreshing = false
            }
        }
    }

    /** Reads today's top apps again. Also called when you come back to the app, maybe from allowing it. */
    fun loadScreenTime() {
        viewModelScope.launch {
            val before = screenTime
            val now = try {
                withContext(Dispatchers.IO) { readScreenTime() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch // The card is extra: keep what it showed.
            }
            screenTime = now
            // Just allowed: save the days the phone still remembers, and start the nightly saving.
            if (before !is ScreenTimeState.Ready && now is ScreenTimeState.Ready) ScreenTimeWorker.schedule(getApplication())
        }
    }

    /** The year is loaded anyway, so the widget's "Days without ⏳" bar gets the same numbers. */
    private suspend fun showStreakOnWidget(records: List<DayRecord>) {
        val today = SheetConfig.logicalDate()
        val lnsDates = records.filter { it.lns }.map { it.date }.toSet()
        try {
            WidgetState.showStreak(getApplication(), today, LnsStreak.of(lnsDates, today))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The widget is optional; a failure here must never affect Analytics.
        }
    }
}
