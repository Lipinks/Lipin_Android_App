package com.example.helloworld

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Saves each finished day's top apps to the sheet, soon after midnight. Android can hold
 * background work back while the phone sleeps, so every run saves all the days that are still
 * missing, not only yesterday. A run with nothing to save doesn't go online.
 */
class ScreenTimeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val log = UsageLog(context)
        if (!log.allowed) return Result.success()
        try {
            val today = LocalDate.now()
            val events = log.events(today.minusDays(ScreenTime.LOG_DAYS))
            val days = ScreenTime.daysToSave(today, AppSettings.screenTimeSavedUntil(context), log.firstWholeDay(events) ?: today)
            if (days.isEmpty()) return Result.success()

            val token = GoogleAuth(context).accessToken() ?: throw SignInNeededException()
            val cells = days.associateWith { ScreenTime.cell(log.topApps(events, it)) }.filterValues { it.isNotEmpty() }
            RoutineRepository(SheetsApi(token)).saveTopApps(cells)
            AppSettings.setScreenTimeSaved(context, until = days.last())
            return Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Shown on the card. The days stay unsaved, so a later run tries them again.
            AppSettings.setScreenTimeProblem(context, friendlyMessage(e, context.packageName))
            return if (runAttemptCount < RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val RETRIES = 3
        private const val EVERY_HOURS = 6L

        /**
         * Saves what's missing now, and then just after each midnight and every six hours from
         * there. Called whenever the app opens, which also puts the runs back on midnight.
         */
        fun schedule(context: Context) {
            if (!UsageLog(context).allowed) return
            val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val nightly = PeriodicWorkRequestBuilder<ScreenTimeWorker>(EVERY_HOURS, TimeUnit.HOURS)
                .setInitialDelay(untilAfterMidnight(LocalDateTime.now()).toMinutes(), TimeUnit.MINUTES)
                .setConstraints(online)
                .build()
            val now = OneTimeWorkRequestBuilder<ScreenTimeWorker>().setConstraints(online).build()
            try {
                WorkManager.getInstance(context).apply {
                    enqueueUniquePeriodicWork("screen-time", ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, nightly)
                    enqueueUniqueWork("screen-time-now", ExistingWorkPolicy.KEEP, now)
                }
            } catch (e: Exception) {
                // Saving screen time is extra; a failure here must never stop Lipin from opening.
            }
        }

        /** How long until 12:05 AM, when the day before is surely over. */
        internal fun untilAfterMidnight(now: LocalDateTime): Duration =
            Duration.between(now, now.toLocalDate().plusDays(1).atTime(0, 5))
    }
}
