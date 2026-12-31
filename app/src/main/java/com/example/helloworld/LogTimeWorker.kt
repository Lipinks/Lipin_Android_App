package com.example.helloworld

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.LocalTime

/**
 * Saves a widget tap to the sheet in the background. It reads the day's row first: if that time
 * is already filled it leaves it alone, otherwise it writes just that one cell. Either way the
 * widget then shows the sheet's real times and the year's "Days without ⏳" bar. Without
 * internet it waits, and saves the time you tapped (not the time it finally runs) once you're
 * back online.
 */
class LogTimeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // No field means the refresh button: read the row and show it, without writing anything.
        val field = inputData.getString(KEY_FIELD)?.let { name -> RoutineField.entries.firstOrNull { it.name == name } }
        val date = LocalDate.parse(inputData.getString(KEY_DATE) ?: return Result.failure())
        val time = inputData.getString(KEY_TIME)?.let(LocalTime::parse)
        val context = applicationContext
        val failed = if (field == null) "Couldn't refresh" else "Not saved"

        // The app asks for a refresh when ⏳ changes; skip it if there's no widget to update.
        if (field == null && !WidgetState.hasWidgets(context)) return Result.success()

        try {
            val token = GoogleAuth(context).accessToken()
            if (token == null) {
                WidgetState.finish(context, date, field, times = null, message = "$failed. Open Lipin to sign in again.")
                return Result.success()
            }
            val repository = RoutineRepository(SheetsApi(token))
            val loaded = repository.load(date)
            if (loaded == null) {
                WidgetState.finish(context, date, field, times = null, message = "No row for this date in ${SheetConfig.tabName(date.year)}.")
                return Result.success()
            }
            var entry = loaded.entry
            var message: String? = null
            var reachedOffice = false
            if (field != null && time != null) {
                val existing = entry.time(field)
                if (existing == null) {
                    entry = entry.withTime(field, time)
                    // The day was open when you tapped, also if the save had to wait for internet.
                    repository.save(date, entry, listOf(field), today = date)
                    reachedOffice = field == RoutineField.OFFICE_IN && FamilyMessage.isNews(date, SheetConfig.logicalDate(), existing, time)
                } else {
                    message = alreadyMessage(field, existing)
                }
            }
            val streak = loadStreak(repository, date)
            WidgetState.finish(context, date, field, WidgetState.FIELDS.associateWith { entry.time(it) }, message, streak)
            if (reachedOffice && time != null) offerToTellFamily(time)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            WidgetState.finish(
                context, date, field, times = null,
                message = "$failed: ${friendlyMessage(e, context.packageName, tabName = SheetConfig.tabName(date.year))} Tap again.",
            )
        }
        return Result.success()
    }

    /**
     * Reads the year's ⏳ column for the "Days without ⏳" bar. The time is already saved by now,
     * so a failure here only keeps the bar as it was.
     */
    private suspend fun loadStreak(repository: RoutineRepository, date: LocalDate): LnsStreak? = try {
        LnsStreak.of(repository.loadLnsDates(date.year), date)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The time is already saved, so a failure here must not say otherwise on the widget. */
    private fun offerToTellFamily(time: LocalTime) {
        try {
            FamilyNotification.show(applicationContext, time)
        } catch (e: Exception) {
            // The question is extra.
        }
    }

    /** Only used on Android 11 and older, which show a brief notification while saving. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Saving from the widget", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_heart)
            .setContentTitle("Saving to your sheet…")
            .setSilent(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val KEY_FIELD = "field"
        private const val KEY_DATE = "date"
        private const val KEY_TIME = "time"
        private const val CHANNEL_ID = "widget_saving"
        private const val NOTIFICATION_ID = 4101

        fun enqueue(context: Context, field: RoutineField, date: LocalDate, time: LocalTime) {
            val request = OneTimeWorkRequestBuilder<LogTimeWorker>()
                .setInputData(workDataOf(KEY_FIELD to field.name, KEY_DATE to date.toString(), KEY_TIME to time.toString()))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                // Run straight away when possible.
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            // A second tap on the same button while it's still saving is ignored.
            WorkManager.getInstance(context).enqueueUniqueWork("log-${field.name}", ExistingWorkPolicy.KEEP, request)
        }

        /** Re-reads [date]'s row and shows its times on the widget. */
        fun enqueueRefresh(context: Context, date: LocalDate) {
            val request = OneTimeWorkRequestBuilder<LogTimeWorker>()
                .setInputData(workDataOf(KEY_DATE to date.toString()))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("refresh-widget", ExistingWorkPolicy.KEEP, request)
        }
    }
}
