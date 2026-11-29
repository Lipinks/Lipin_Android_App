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

/** Where the sync with your sheet's Outfit Tracker tab and Google Drive stands. */
sealed interface BackupState {
    data object Idle : BackupState
    data object Running : BackupState
    data class Failed(val message: String) : BackupState
}

/**
 * Your clothes photos (shirts, pants, T-shirts, shorts): kept on the phone, listed in the
 * "Outfit Tracker" tab of your Daily Routines sheet, photos backed up to Google Drive, and queued
 * by when you last wore each one (from those columns of the sheet).
 */
class WardrobeViewModel(application: Application) : AndroidViewModel(application) {

    /** Every clothes photo, or null until the saved list is read. */
    var garments by mutableStateOf<List<Garment>?>(null)
        private set

    /** What you wore each day, from the sheet plus days saved since. */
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

    /** What the Outfit Tracker tab said for each photo the last time the two matched. */
    private var synced: Map<String, String> = emptyMap()
    private val saving = Mutex()
    private val syncing = Mutex()

    /** Photos that aren't on Drive yet. */
    val waitingForBackup: Int get() = garments.orEmpty().count { it.driveId == null }

    /** The named photos of [kind], worn longest ago first. */
    fun queue(kind: GarmentKind): List<QueuedGarment> = WardrobeQueue.order(garments.orEmpty(), history, kind)

    fun photoFile(garment: Garment) = store.photoFile(garment.photo)

    init {
        viewModelScope.launch {
            val saved = store.load()
            pendingDeletes = saved.pendingDeletes
            synced = saved.synced
            garments = saved.garments
            if (saved.garments.isNotEmpty()) loadHistory()
            // Pick up names changed in the sheet, without popping up Google's Drive consent page.
            sync(quiet = true, askConsent = false)
        }
    }

    /** Reads every day's clothes from the sheet. */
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

    /** The refresh button: what you wore, and the Outfit Tracker tab. */
    fun refresh() {
        loadHistory()
        viewModelScope.launch { sync(quiet = true, askConsent = false) }
    }

    /** Daily entry loaded or saved [date]: [worn] is what the sheet has for it now. */
    fun noteDay(date: LocalDate, worn: Worn) {
        history = if (worn.isEmpty) history - date else history + (date to worn)
    }

    /** Adds picked photos as [kind], in the order picked, then backs them up. */
    fun addPhotos(uris: List<Uri>, kind: GarmentKind) {
        if (uris.isEmpty()) return
        importing = true
        viewModelScope.launch {
            var added = 0
            try {
                val start = System.currentTimeMillis()
                for ((i, uri) in uris.withIndex()) {
                    val photo = store.importPhoto(uri)
                    change { it + Garment(id = UUID.randomUUID().toString(), photo = photo, kind = kind, addedAt = start + i) }
                    added++
                }
                messageChannel.send(
                    if (added == 1) "Added 1 photo to ${kind.plural}. Tap it to pick its name from your sheet."
                    else "Added $added photos to ${kind.plural}. Tap each one to pick its name from your sheet."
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
            sync(quiet = true, askConsent = true)
        }
    }

    /** Sets what a photo is (shirt, pant, …) and its name from the sheet's dropdown. */
    fun link(id: String, kind: GarmentKind, name: String) {
        viewModelScope.launch {
            change { list -> list.map { if (it.id == id) it.copy(kind = kind, name = name.trim()) else it } }
            sync(quiet = true, askConsent = false)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val garment = garments.orEmpty().firstOrNull { it.id == id } ?: return@launch
            garment.driveId?.let { pendingDeletes = pendingDeletes + it }
            change { list -> list.filterNot { it.id == id } }
            store.deletePhoto(garment.photo)
            sync(quiet = true, askConsent = false)
        }
    }

    fun backUpNow() {
        viewModelScope.launch { sync(quiet = false, askConsent = true) }
    }

    /** Brings the photos listed in the Outfit Tracker tab onto this phone (a new phone). */
    fun restore() {
        if (restoring) return
        restoring = true
        viewModelScope.launch {
            try {
                sync(quiet = false, askConsent = true)
            } finally {
                restoring = false
            }
        }
    }

    /**
     * Brings in changes made in the Outfit Tracker tab, backs photos up to Drive (when Google
     * allows it), and writes the list back to the tab. [quiet] skips the "backed up" message for
     * automatic runs; [askConsent] lets Google show its Drive consent page if it needs to.
     */
    private suspend fun sync(quiet: Boolean, askConsent: Boolean) {
        val driveToken = driveToken(askConsent) { syncWith(it, quiet = false) }
        syncWith(driveToken, quiet)
    }

    private suspend fun syncWith(driveToken: String?, quiet: Boolean) = syncing.withLock {
        val start = garments ?: return@withLock
        // Without a Drive token, keep showing why (for example "Tap Back up now…").
        val driveIssue = backup as? BackupState.Failed
        backup = BackupState.Running
        try {
            val sheetsToken = googleAuth.accessToken() ?: throw SignInNeededException()
            val tracker = OutfitTracker(SheetsApi(sheetsToken))

            // 1. Kinds and names changed in the sheet.
            val sheet = tracker.read()
            val merged = OutfitSync.merge(start, sheet.rows, synced, pendingDeletes)
            val fromSheet = merged.garments.filter { m -> start.firstOrNull { it.id == m.id }?.let { it.kind != m.kind || it.name != m.name } == true }
            if (fromSheet.isNotEmpty()) {
                change { current -> current.map { g -> fromSheet.firstOrNull { it.id == g.id }?.let { g.copy(kind = it.kind, name = it.name) } ?: g } }
            }

            // Only call Drive when there's something to do (always on the first sync, which also
            // bins the old JSON list).
            val driveWork = synced.isEmpty() || pendingDeletes.isNotEmpty() || merged.toDownload.isNotEmpty() ||
                garments.orEmpty().any { it.driveId == null || it.driveName != WardrobeBackup.driveName(it) }
            if (driveToken != null && driveWork) {
                val drive = WardrobeBackup(DriveApi(driveToken), store)
                // 2. Photos added on another phone.
                val downloaded = drive.download(merged.toDownload)
                if (downloaded.isNotEmpty()) {
                    change { current -> current + downloaded.filter { d -> current.none { it.id == d.id } } }
                    messageChannel.send("Added ${downloaded.size} photos from your Outfit Tracker ✓")
                }

                // 3. New photos up to Drive, renamed ones renamed, deleted ones to Drive's bin.
                val deletes = pendingDeletes
                val done = drive.backUp(garments.orEmpty(), deletes) { uploaded ->
                    change { current -> withDriveIds(current, uploaded) }
                }
                pendingDeletes = pendingDeletes - deletes.toSet()
                change { current -> withDriveIds(current, done) }
            }

            // 4. The list, back to the sheet, each row with its own columns (Brand, Color …). Rows
            // from another phone that aren't here yet, and rows typed without a photo, stay.
            val list = OutfitSync.rowsToWrite(garments.orEmpty(), sheet.rows, merged.keep)
            if (OutfitSync.rowsDiffer(list, sheet.rows)) tracker.write(list, sheet.width)
            synced = list.filter { it.hasId }.associate { it.garment.id to OutfitSync.key(it.garment) }
            change { it }
            backup = if (driveToken == null && driveIssue != null) driveIssue else BackupState.Idle
            if (!quiet && driveToken != null) messageChannel.send("Clothes backed up and listed in your Outfit Tracker ✓")
        } catch (e: CancellationException) {
            throw e
        } catch (e: SheetLayoutException) {
            backup = BackupState.Failed(e.message.orEmpty())
        } catch (e: DriveApiException) {
            backup = BackupState.Failed(driveProblem(e))
        } catch (e: Exception) {
            backup = BackupState.Failed(friendlyMessage(e, getApplication<Application>().packageName))
        }
    }

    private fun withDriveIds(current: List<Garment>, from: List<Garment>): List<Garment> = current.map { garment ->
        val backedUp = from.firstOrNull { it.id == garment.id } ?: return@map garment
        garment.copy(driveId = backedUp.driveId ?: garment.driveId, driveName = backedUp.driveName ?: garment.driveName)
    }

    /**
     * A Drive access token, or null when Google first needs your OK. With [askConsent], Google's
     * consent page opens and [next] runs with the token once you allow it; without, the photos
     * just wait for you to tap Back up now.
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
                    backup = BackupState.Failed("Drive access wasn't allowed, so your clothes photos aren't backed up yet.")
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

    /** Changes the list and saves it on the phone straight away. */
    private suspend fun change(update: (List<Garment>) -> List<Garment>) = saving.withLock {
        val next = update(garments.orEmpty())
        garments = next
        store.save(next, pendingDeletes, synced)
    }
}
