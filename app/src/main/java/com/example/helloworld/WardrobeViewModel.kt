package com.example.helloworld

import android.app.Activity
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.util.UUID

/** Where the Google Drive backup stands. */
sealed interface BackupState {
    data object Idle : BackupState
    data object Running : BackupState
    data class Failed(val message: String) : BackupState
}

/**
 * Your outfit photos: kept on the phone, backed up to Google Drive, and queued by when you last
 * wore each one (from the Shirt and Pant columns of your Daily Routines sheet).
 */
class WardrobeViewModel(application: Application) : AndroidViewModel(application) {

    /** Every outfit, or null until the saved list is read. */
    var outfits by mutableStateOf<List<Outfit>?>(null)
        private set

    /** Shirt and Pant per day, from the sheet plus days saved since. */
    var history by mutableStateOf<Map<LocalDate, Worn>>(emptyMap())
        private set
    var historyError by mutableStateOf<String?>(null)
        private set
    var loadingHistory by mutableStateOf(false)
        private set

    var backup by mutableStateOf<BackupState>(BackupState.Idle)
        private set
    var restoring by mutableStateOf(false)
        private set
    var importing by mutableStateOf(false)
        private set

    /** Set when Google needs you to allow Drive access; the screen shows Google's consent page. */
    var driveConsent by mutableStateOf<PendingIntent?>(null)
        private set
    private var afterDriveConsent: (suspend (String) -> Unit)? = null

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val store = OutfitStore(application)
    private val googleAuth = GoogleAuth(application)
    private var pendingDeletes: List<String> = emptyList()
    private val saving = Mutex()
    private val backingUp = Mutex()

    /** Outfits whose photos aren't on Drive yet. */
    val waitingForBackup: Int get() = outfits.orEmpty().count { it.driveId == null }

    /** The linked outfits, worn longest ago first. */
    fun queue(): List<QueuedOutfit> = WardrobeQueue.order(outfits.orEmpty(), history)

    fun photoFile(outfit: Outfit) = store.photoFile(outfit.photo)

    init {
        viewModelScope.launch {
            val saved = store.load()
            pendingDeletes = saved.pendingDeletes
            outfits = saved.outfits
            if (saved.outfits.isNotEmpty()) {
                loadHistory()
                // Finish a backup that didn't complete last time, without popping up Google's consent page.
                if (saved.outfits.any { it.driveId == null } || pendingDeletes.isNotEmpty()) backUp(quiet = true, askConsent = false)
            }
        }
    }

    /** Reads every day's Shirt and Pant from the sheet. */
    fun loadHistory() {
        if (loadingHistory) return
        loadingHistory = true
        viewModelScope.launch {
            try {
                val token = googleAuth.accessToken() ?: throw SignInNeededException()
                history = RoutineRepository(SheetsApi(token)).loadOutfitHistory()
                historyError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                historyError = friendlyMessage(e, getApplication<Application>().packageName)
            } finally {
                loadingHistory = false
            }
        }
    }

    /** Daily entry loaded or saved [date]: its Shirt and Pant are what the sheet has now. */
    fun noteDay(date: LocalDate, shirt: String, pant: String) {
        val worn = Worn(shirt.trim(), pant.trim())
        history = if (worn.shirt.isEmpty() && worn.pant.isEmpty()) history - date else history + (date to worn)
    }

    /** Adds picked photos as new outfits, in the order picked, then backs them up. */
    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        importing = true
        viewModelScope.launch {
            var added = 0
            try {
                val start = System.currentTimeMillis()
                for ((i, uri) in uris.withIndex()) {
                    val photo = store.importPhoto(uri)
                    change { it + Outfit(id = UUID.randomUUID().toString(), photo = photo, addedAt = start + i) }
                    added++
                }
                messageChannel.send(
                    if (added == 1) "Added 1 outfit. Tap it to link its shirt and pant."
                    else "Added $added outfits. Tap each one to link its shirt and pant."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Added $added of ${uris.size}. ${e.message ?: "Couldn't read a photo."}")
            } finally {
                importing = false
            }
            // The first photos: read what you've worn so far, so the queue is right straight away.
            if (history.isEmpty()) loadHistory()
            // You just added photos, so this is a good moment to ask for Drive access the first time.
            backUp(quiet = true, askConsent = true)
        }
    }

    fun link(id: String, shirt: String, pant: String) {
        viewModelScope.launch {
            change { list -> list.map { if (it.id == id) it.copy(shirt = shirt.trim(), pant = pant.trim()) else it } }
            backUp(quiet = true, askConsent = false)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val outfit = outfits.orEmpty().firstOrNull { it.id == id } ?: return@launch
            outfit.driveId?.let { pendingDeletes = pendingDeletes + it }
            change { list -> list.filterNot { it.id == id } }
            store.deletePhoto(outfit.photo)
            backUp(quiet = true, askConsent = false)
        }
    }

    fun backUpNow() {
        viewModelScope.launch { backUp(quiet = false, askConsent = true) }
    }

    /** Brings the outfits back from Google Drive (on a new phone). */
    fun restore() {
        if (restoring) return
        restoring = true
        viewModelScope.launch {
            try {
                val token = driveToken(askConsent = true) { restoreWith(it) } ?: return@launch
                restoreWith(token)
            } finally {
                restoring = false
            }
        }
    }

    private suspend fun restoreWith(token: String) {
        try {
            val restored = WardrobeBackup(DriveApi(token), store).restore()
            if (restored == null) {
                messageChannel.send("No outfits backed up in Google Drive yet.")
                return
            }
            change { current -> current + restored.filter { r -> current.none { it.id == r.id } } }
            messageChannel.send("Restored ${restored.size} outfits from Google Drive ✓")
            loadHistory()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            messageChannel.send("Couldn't restore. ${driveProblem(e)}")
        }
    }

    /**
     * Uploads new photos and the list. [quiet] skips the "backed up" message for automatic runs;
     * [askConsent] lets Google show its Drive consent page if it needs to.
     */
    private suspend fun backUp(quiet: Boolean, askConsent: Boolean) {
        val token = driveToken(askConsent) { backUpWith(it, quiet = false) } ?: return
        backUpWith(token, quiet)
    }

    private suspend fun backUpWith(token: String, quiet: Boolean) = backingUp.withLock {
        val start = outfits ?: return@withLock
        backup = BackupState.Running
        try {
            val deletes = pendingDeletes
            // Outfits may change while photos upload, so only the Drive ids and names are copied over.
            val done = WardrobeBackup(DriveApi(token), store).backUp(start, deletes) { uploaded ->
                change { current -> withDriveIds(current, uploaded) }
            }
            pendingDeletes = pendingDeletes - deletes.toSet()
            change { current -> withDriveIds(current, done) }
            backup = BackupState.Idle
            if (!quiet) messageChannel.send("Outfits backed up to Google Drive ✓")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            backup = BackupState.Failed(driveProblem(e))
        }
    }

    private fun withDriveIds(current: List<Outfit>, from: List<Outfit>): List<Outfit> = current.map { outfit ->
        val backedUp = from.firstOrNull { it.id == outfit.id } ?: return@map outfit
        outfit.copy(driveId = backedUp.driveId ?: outfit.driveId, driveName = backedUp.driveName ?: outfit.driveName)
    }

    /**
     * A Drive access token, or null when Google first needs your OK. With [askConsent], Google's
     * consent page opens and [next] runs with the token once you allow it; without, the backup
     * just waits for you to tap Back up now.
     */
    private suspend fun driveToken(askConsent: Boolean, next: suspend (String) -> Unit): String? {
        return try {
            val result = googleAuth.client.authorize(googleAuth.driveRequest).await()
            val token = result.accessToken
            if (result.hasResolution() || token == null) {
                if (!askConsent) {
                    backup = BackupState.Failed("Tap Back up now to allow Google Drive access.")
                    return null
                }
                val consent = result.pendingIntent ?: throw IllegalStateException("Google didn't offer Drive access.")
                afterDriveConsent = next
                driveConsent = consent
                null
            } else {
                token
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            backup = BackupState.Failed(friendlyMessage(e, getApplication<Application>().packageName))
            null
        }
    }

    fun onDriveConsentLaunched() {
        driveConsent = null
    }

    fun onDriveConsentResult(resultCode: Int, data: Intent?) {
        val next = afterDriveConsent ?: return
        afterDriveConsent = null
        viewModelScope.launch {
            try {
                if (resultCode != Activity.RESULT_OK || data == null) {
                    backup = BackupState.Failed("Drive access wasn't allowed, so your outfit photos aren't backed up yet.")
                    return@launch
                }
                val token = googleAuth.client.getAuthorizationResultFromIntent(data).accessToken
                    ?: throw IllegalStateException("Google didn't return Drive access.")
                next(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                backup = BackupState.Failed(friendlyMessage(e, getApplication<Application>().packageName))
            }
        }
    }

    /** Changes the outfit list and saves it on the phone straight away. */
    private suspend fun change(update: (List<Outfit>) -> List<Outfit>) = saving.withLock {
        val next = update(outfits.orEmpty())
        outfits = next
        store.save(next, pendingDeletes)
    }
}
