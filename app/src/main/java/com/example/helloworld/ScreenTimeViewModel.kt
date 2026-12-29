package com.example.helloworld

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

/** The most used apps, for the bottom of Daily entry (a day) and for Analytics (a week). */
class ScreenTimeViewModel(application: Application) : AndroidViewModel(application) {

    /** Null until it's been read. */
    var state by mutableStateOf<ScreenTimeState?>(null)
        private set

    /** The week Analytics shows: 0 is this week, 1 the one before. */
    var weeksBack by mutableIntStateOf(0)
        private set

    /** Reads it from the phone. Tests give their own. */
    internal var read: () -> ScreenTimeState = {
        if (!UsageLog(application).allowed) {
            ScreenTimeState.NotAllowed
        } else {
            ScreenTimeState.Ready(
                record = ScreenTimeStore(application).catchUp(),
                today = LocalDate.now(),
                savedUntil = AppSettings.screenTimeSavedUntil(application),
                problem = AppSettings.screenTimeProblem(application),
            )
        }
    }

    private var job: Job? = null

    fun showWeek(weeksBack: Int) {
        this.weeksBack = weeksBack
    }

    fun load() {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            val before = state
            val now = try {
                withContext(Dispatchers.IO) { read() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@launch // The cards are extra: keep what they showed.
            }
            state = now
            // Just allowed: save the days the phone still remembers, and start the nightly saving.
            if (before == ScreenTimeState.NotAllowed && now is ScreenTimeState.Ready) ScreenTimeWorker.schedule(getApplication())
        }
    }
}
