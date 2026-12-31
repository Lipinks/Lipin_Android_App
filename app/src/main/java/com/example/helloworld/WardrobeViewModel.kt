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
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** Where the sync with your sheet's Outfit Tracker tab and Google Drive stands. */
sealed interface BackupState {
    data object Idle : BackupState
    data object Running : BackupState
    data class Failed(val message: String) : BackupState
}

/**
 * Your clothes (shirts, pants, T-shirts, shorts) with their photos and details: kept on the phone,
 * listed in the "Outfit Tracker" tab of your Daily Routines sheet, photos backed up to Google
 * Drive, and queued by when you last wore each one (from those columns of the sheet).
 */
class WardrobeViewModel(application: Application) : AndroidViewModel(application) {

    /** Every piece of clothing, or null until the saved list is read. */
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
    /** The clothes form, while it's open. */
    var draft by mutableStateOf<ClothesDraft?>(null)
        private set
    /** A photo picked for the form is being copied in. */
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

    /** Your Daily Routines sheet. Tests put a stand-in here. */
    internal var sheets: suspend () -> SheetsApi = { SheetsApi(googleAuth.accessToken() ?: throw SignInNeededException()) }
    private var pendingDeletes: List<String> = emptyList()

    /** What the Outfit Tracker tab said for each photo the last time the two matched. */
    private var synced: Map<String, String> = emptyMap()
    private var syncedDetails: Map<String, Map<Detail, String>> = emptyMap()

    /** Clothes whose names still have to go into their dropdown list in the sheet. */
    private var toList: List<String> = emptyList()
    private val saving = Mutex()
    private val syncing = Mutex()

    /** Photos that aren't on Drive yet. */
    val waitingForBackup: Int get() = garments.orEmpty().count { it.needsBackup }

    /** The clothes of [kind] you've kept in the queue, worn longest ago first. */
    fun queue(kind: GarmentKind): List<QueuedGarment> = WardrobeQueue.order(garments.orEmpty().filter { it.inQueue }, history, kind)

    /** The photo to show, or null without one. */
    fun photoFile(garment: Garment): File? = photoFile(garment.photo)
    fun photoFile(photo: String): File? = if (photo.isEmpty()) null else store.photoFile(photo)

    init {
        viewModelScope.launch {
            val saved = store.load()
            pendingDeletes = saved.pendingDeletes
            synced = saved.synced
            syncedDetails = saved.syncedDetails
            toList = saved.toList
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
                val repository = RoutineRepository(sheets())
                val year = SheetConfig.thisYear
                // Last year's days too, so in January the queue still knows what was worn longest ago.
                // Their tab may be missing or laid out differently: then this year's days are all there is.
                val before = if (year <= SheetConfig.FIRST_YEAR) emptyMap() else try {
                    repository.loadOutfitHistory(year - 1)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyMap()
                }
                history = before + repository.loadOutfitHistory(year)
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

    fun startAdding() {
        draft = ClothesDraft()
    }

    fun startEditing(garment: Garment) {
        draft = ClothesDraft(garment)
    }

    fun updateDraft(change: (ClothesDraft) -> ClothesDraft) {
        draft = draft?.let(change)
    }

    /** Copies a picked photo in for the form. The clothes keep their old one until you save. */
    fun pickPhoto(uri: Uri) {
        val editing = draft ?: return
        importing = true
        viewModelScope.launch {
            try {
                val photo = store.importPhoto(uri)
                val current = draft
                if (current == null || current.original?.id != editing.original?.id) {
                    store.deletePhoto(photo) // the form was closed meanwhile
                } else {
                    draft = current.copy(photo = photo)
                    dropUnsavedPhoto(current)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Couldn't read that photo. ${e.message.orEmpty()}".trim())
            } finally {
                importing = false
            }
        }
    }

    /** Closes the form without saving. */
    fun closeDraft() {
        val closed = draft ?: return
        draft = null
        viewModelScope.launch { dropUnsavedPhoto(closed) }
    }

    private suspend fun dropUnsavedPhoto(draft: ClothesDraft) {
        if (draft.photo != draft.original?.photo) store.deletePhoto(draft.photo)
    }

    /**
     * Saves the form on the phone, then in the sheet: a new piece gets its own row in the Outfit
     * Tracker and its name in the dropdown list of its kind. [listed] are the names already in the
     * sheet, so one you type is spelled the way it is there.
     */
    fun saveDraft(listed: Map<GarmentKind, List<String>>) {
        val form = draft ?: return
        if (importing) return
        form.problem(garments.orEmpty())?.let { problem ->
            messageChannel.trySend(problem)
            return
        }
        if (!form.isDirty) {
            draft = null
            return
        }
        val kind = form.kind ?: return
        val typed = form.shownName.trim()
        val name = listed[kind].orEmpty().firstOrNull { it.trim().equals(typed, ignoreCase = true) }?.trim() ?: typed
        draft = null
        viewModelScope.launch {
            val original = form.original
            val newPhoto = form.photo != original?.photo.orEmpty()
            val id = original?.id ?: UUID.randomUUID().toString()
            val newName = original == null || original.kind != kind || original.name.trim() != name
            if (newName) toList = toList - id + id
            if (original == null) {
                val details = form.changedDetails.filterValues { it.isNotEmpty() }
                change { it + Garment(id, form.photo, kind, name, addedAt = System.currentTimeMillis(), details = details) }
            } else {
                // The old photo goes to Drive's bin and the new one is uploaded in its place.
                val before = garments.orEmpty().firstOrNull { it.id == id }
                if (newPhoto) before?.driveId?.let { pendingDeletes = pendingDeletes + it }
                change { list ->
                    list.map { g ->
                        if (g.id != id) return@map g
                        val changed = g.copy(
                            kind = if (newName) kind else g.kind,
                            name = if (newName) name else g.name,
                            details = g.details + form.changedDetails,
                        )
                        if (newPhoto) changed.copy(photo = form.photo, driveId = null, driveName = null) else changed
                    }
                }
                if (newPhoto) store.deletePhoto(before?.photo.orEmpty())
            }
            // The first clothes: read what you've worn so far, so the queue is right straight away.
            if (history.isEmpty()) loadHistory()
            // With a new photo this is a good moment to ask for Drive access the first time.
            val result = sync(quiet = true, askConsent = newPhoto && form.photo.isNotEmpty())
            val noColumn = result.missingColumns.filter { form.changedDetails[it].orEmpty().isNotEmpty() }
            messageChannel.send(
                when {
                    !result.inSheet -> "Saved on this phone. It goes to your sheet the next time the app can reach it."
                    result.listProblem != null -> "\"$name\" is in your Outfit Tracker. ${result.listProblem}"
                    noColumn.isNotEmpty() ->
                        "Saved, but your Outfit Tracker has no ${noColumn.joinToString(" or ") { "\"${it.heading}\"" }} column, so that's only on this phone."
                    newName -> "\"$name\" is in your Outfit Tracker and ${kind.label} list ✓"
                    else -> "Saved to your Outfit Tracker ✓"
                },
            )
        }
    }

    /** Puts clothes in Daily entry's queue or takes them out. The sheet hears about it with [saveQueue]. */
    fun setInQueue(id: String, inQueue: Boolean) {
        viewModelScope.launch {
            change { list -> list.map { if (it.id == id) it.copy(details = it.details + (Detail.IN_QUEUE to if (inQueue) "" else Detail.NO)) else it } }
        }
    }

    /** You've finished choosing the queue: brings the sheet up to date. */
    fun saveQueue() {
        viewModelScope.launch { sync(quiet = true, askConsent = false) }
    }

    fun delete(id: String) {
        draft?.let { open -> if (open.original?.id == id) closeDraft() }
        viewModelScope.launch {
            val garment = garments.orEmpty().firstOrNull { it.id == id } ?: return@launch
            garment.driveId?.let { pendingDeletes = pendingDeletes + it }
            toList = toList - id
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
     * How a sync went. [inSheet]: the Outfit Tracker has everything on this phone. [listProblem]:
     * why a name couldn't go in its dropdown list. [missingColumns]: details the tab has no column for.
     */
    private data class SyncResult(
        val inSheet: Boolean = false,
        val listProblem: String? = null,
        val missingColumns: Set<Detail> = emptySet(),
    )

    /**
     * Brings in changes made in the Outfit Tracker tab, backs photos up to Drive (when Google
     * allows it), and writes the list back to the tab. [quiet] skips the "backed up" message for
     * automatic runs; [askConsent] lets Google show its Drive consent page if it needs to.
     */
    private suspend fun sync(quiet: Boolean, askConsent: Boolean): SyncResult {
        val driveToken = driveToken(askConsent) { syncWith(it, quiet = false) }
        return syncWith(driveToken, quiet)
    }

    private suspend fun syncWith(driveToken: String?, quiet: Boolean): SyncResult = syncing.withLock {
        if (garments == null) return@withLock SyncResult()
        var result = SyncResult()
        // Without a Drive token, keep showing why (for example "Tap Back up now…").
        val driveIssue = backup as? BackupState.Failed
        backup = BackupState.Running
        try {
            val api = sheets()
            val tracker = OutfitTracker(api)

            // 1. What changed in the sheet: names, kinds and details.
            var sheet = tracker.read()
            var keep = emptyList<TrackerRow>()
            var toDownload = emptyList<Garment>()
            val deleted = pendingDeletes
            suspend fun takeIn() = change { current ->
                val merged = OutfitSync.merge(current, sheet.rows, synced, deleted, syncedDetails, sheet.columns.keys)
                keep = merged.keep
                toDownload = merged.toDownload
                merged.garments
            }
            takeIn()

            // Only call Drive when there's something to do (always on the first sync, which also
            // bins the old JSON list). If Drive fails, the sheet still gets the list.
            val driveWork = synced.isEmpty() || pendingDeletes.isNotEmpty() || toDownload.isNotEmpty() ||
                garments.orEmpty().any { it.photo.isNotEmpty() && (it.driveId == null || it.driveName != WardrobeBackup.driveName(it)) }
            val driveFailed = if (driveToken != null && driveWork) backUpPhotos(driveToken, toDownload) else null
            // Photos can take minutes. What changed in the tab meanwhile is taken in again, so the
            // write below is based on the tab as it is now, not as it was before the upload.
            if (driveToken != null && driveWork) {
                sheet = tracker.read()
                takeIn()
            }

            // 2. The list, back to the sheet. Rows from another phone that aren't here yet, and rows
            // you typed yourself, stay.
            val list = OutfitSync.rowsToWrite(garments.orEmpty(), sheet.rows, keep, sheet.columns)
            if (OutfitSync.rowsDiffer(list, sheet.rows)) tracker.write(list, sheet.width, before = sheet.cells)
            val rows = list.filter { it.hasId }.map { it.garment }
            synced = rows.associate { it.id to OutfitSync.key(it) }
            syncedDetails = rows.associate { g -> g.id to g.details.filterKeys { it in sheet.columns } }
            change { it }
            result = SyncResult(inSheet = true, missingColumns = Detail.entries.toSet() - sheet.columns.keys - Detail.IN_QUEUE)

            // 3. New names, into the dropdown lists of the Daily Routines tab.
            result = result.copy(listProblem = addToLists(ClothesList(api)))

            backup = driveFailed ?: if (driveToken == null && driveIssue != null) driveIssue else BackupState.Idle
            if (!quiet && driveToken != null && driveFailed == null) messageChannel.send("Clothes backed up and listed in your Outfit Tracker ✓")
        } catch (e: CancellationException) {
            throw e
        } catch (e: SheetLayoutException) {
            backup = BackupState.Failed(e.message.orEmpty())
        } catch (e: Exception) {
            backup = BackupState.Failed(friendlyMessage(e, getApplication<Application>().packageName))
        }
        result
    }

    /** Photos to and from Drive. Returns what went wrong, if Drive refused something. */
    private suspend fun backUpPhotos(driveToken: String, toDownload: List<Garment>): BackupState.Failed? = try {
        val drive = WardrobeBackup(DriveApi(driveToken), store)
        // Photos added on another phone.
        val downloaded = drive.download(toDownload)
        if (downloaded.isNotEmpty()) {
            change { current -> current + downloaded.filter { d -> current.none { it.id == d.id } } }
            messageChannel.send("Added ${downloaded.size} photos from your Outfit Tracker ✓")
        }
        // New photos up to Drive, renamed ones renamed, deleted ones to Drive's bin.
        val deletes = pendingDeletes
        val done = drive.backUp(garments.orEmpty(), deletes) { uploaded ->
            change { current -> withDriveIds(current, uploaded) }
        }
        pendingDeletes = pendingDeletes - deletes.toSet()
        change { current -> withDriveIds(current, done) }
        null
    } catch (e: DriveApiException) {
        BackupState.Failed(driveProblem(e))
    }

    /**
     * Adds the names of new clothes to their dropdown lists. Returns why the app left a list alone,
     * if it did. Without internet they wait for the next sync.
     */
    private suspend fun addToLists(lists: ClothesList): String? {
        var problem: String? = null
        val waiting = garments.orEmpty().filter { it.id in toList && it.isLinked }
        for ((kind, added) in waiting.groupBy { it.kind }) {
            if (kind == null) continue
            try {
                lists.add(kind, added.map { it.name.trim() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: ClothesListException) {
                problem = e.message
            } catch (e: Exception) {
                val why = friendlyMessage(e, getApplication<Application>().packageName)
                return "Its name isn't in the ${kind.label} list yet: the app tries again next time. $why"
            }
            toList = toList - added.map { it.id }.toSet()
            change { it }
        }
        return problem
    }

    private fun withDriveIds(current: List<Garment>, from: List<Garment>): List<Garment> = current.map { garment ->
        // Not when its photo was changed while the old one was uploading: the new one still has to go.
        val backedUp = from.firstOrNull { it.id == garment.id && it.photo == garment.photo } ?: return@map garment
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
        store.save(WardrobeJson.Saved(next, pendingDeletes, synced, syncedDetails, toList))
    }
}
