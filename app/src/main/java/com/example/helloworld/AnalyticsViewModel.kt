package com.example.helloworld

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.YearMonth

sealed interface AnalyticsState {
    data object Loading : AnalyticsState
    data class Failed(val message: String) : AnalyticsState
    data class Ready(val records: List<DayRecord>) : AnalyticsState
}

/** Loads a year's whole tab for the Analytics screen and remembers the chosen month. */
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

    private val googleAuth = GoogleAuth(application)
    private var job: Job? = null

    /** Another year's month reads that year's tab. */
    fun selectMonth(newMonth: YearMonth) {
        val otherYear = newMonth.year != month.year
        month = newMonth
        if (otherYear) {
            job?.cancel()
            state = AnalyticsState.Loading
            reload()
        }
    }

    /** Fetches the latest data. Called each time you land on the Analytics tab, so new entries show up. */
    fun reload() {
        if (job?.isActive == true) return
        refreshing = true
        val year = month.year
        job = viewModelScope.launch {
            try {
                val token = googleAuth.accessToken() ?: throw SignInNeededException()
                val records = RoutineRepository(SheetsApi(token)).loadYear(year)
                state = AnalyticsState.Ready(records)
                error = null
                if (year == SheetConfig.logicalDate().year) showStreakOnWidget(records)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = friendlyMessage(e, getApplication<Application>().packageName, tabName = SheetConfig.tabName(year))
                if (state is AnalyticsState.Ready) error = message else state = AnalyticsState.Failed(message)
            } finally {
                refreshing = false
            }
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
