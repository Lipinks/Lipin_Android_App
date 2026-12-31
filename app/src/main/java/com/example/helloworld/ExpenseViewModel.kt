package com.example.helloworld

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.time.YearMonth

enum class ExpenseView { ENTRIES, ANALYTICS }

sealed interface ExpenseState {
    data object Loading : ExpenseState
    data class Failed(val message: String) : ExpenseState
    data class Ready(val data: ExpenseData) : ExpenseState
}

/** Loads a year's expenses tab, and adds or edits entries in it. */
class ExpenseViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf<ExpenseState>(ExpenseState.Loading)
        private set
    var month by mutableStateOf(YearMonth.from(SheetConfig.clamp(SheetConfig.calendarToday())))
        private set

    /** Like the "Add Family" box in your Analytics tab: off leaves family expenses out of totals. */
    var includeFamily by mutableStateOf(false)
        private set

    /** Category and mode breakdowns for the whole year instead of the chosen month. */
    var wholeYear by mutableStateOf(false)
        private set

    /** The entry being added or edited, or null when the list is showing. */
    var draft by mutableStateOf<ExpenseDraft?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set

    /** A failed refresh while older data is still on screen. */
    var error by mutableStateOf<String?>(null)
        private set

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val googleAuth = GoogleAuth(application)
    private var loadJob: Job? = null

    /** The quick actions under Remarks, or null until they're read from the phone. */
    var quickRemarks by mutableStateOf<List<String>?>(null)
        private set
    private val quickRemarksStore = QuickRemarksStore(application)

    init {
        viewModelScope.launch { quickRemarksStore.items.collect { quickRemarks = it } }
    }

    fun addQuickRemark(text: String) = changeQuickRemarks { QuickRemarks.add(it, text) }
    fun editQuickRemark(old: String, text: String) = changeQuickRemarks { QuickRemarks.edit(it, old, text) }
    fun deleteQuickRemark(item: String) = changeQuickRemarks { QuickRemarks.delete(it, item) }
    fun restoreQuickRemark(item: String, index: Int) = changeQuickRemarks { QuickRemarks.restore(it, item, index) }

    /** Shows the change straight away, then saves it on the phone. */
    private fun changeQuickRemarks(change: (List<String>) -> List<String>) {
        quickRemarks = change(quickRemarks ?: return)
        viewModelScope.launch {
            try {
                quickRemarksStore.update(change)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Couldn't save your quick actions on this phone. Try again.")
            }
        }
    }

    /** Another year's month reads that year's tab. */
    fun selectMonth(newMonth: YearMonth) {
        val otherYear = newMonth.year != month.year
        month = newMonth
        if (otherYear) {
            loadJob?.cancel()
            state = ExpenseState.Loading
            reload()
        }
    }
    fun changeIncludeFamily(include: Boolean) { includeFamily = include }
    fun changeWholeYear(year: Boolean) { wholeYear = year }

    fun reload() {
        if (loadJob?.isActive == true) return
        if (!ExpenseConfig.isConfigured) {
            state = ExpenseState.Failed(
                "Add your expenses sheet's ID to SheetConfig.kt (ExpenseConfig.SPREADSHEET_ID), " +
                    "then rebuild the app."
            )
            return
        }
        refreshing = true
        val year = month.year
        loadJob = viewModelScope.launch {
            try {
                state = ExpenseState.Ready(repository(year).load())
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (state is ExpenseState.Ready) error = describe(e) else state = ExpenseState.Failed(describe(e))
            } finally {
                refreshing = false
            }
        }
    }

    fun startAdding() {
        val data = (state as? ExpenseState.Ready)?.data ?: return
        val lastMode = data.transactions.maxByOrNull { it.row }?.mode ?: data.modes.firstOrNull().orEmpty()
        draft = ExpenseDraft.forNew(lastMode)
    }

    /** An entry of a locked day can only be viewed in the list. */
    fun startEditing(t: Transaction) {
        if (YearLock.isReadOnly(t.date)) {
            messageChannel.trySend(YearLock.notice(t.date.year))
            return
        }
        draft = ExpenseDraft.forEdit(t)
    }

    fun updateDraft(change: (ExpenseDraft) -> ExpenseDraft) {
        draft = draft?.let(change)
    }

    fun closeEditor() {
        if (!saving) draft = null
    }

    fun saveDraft() {
        val current = draft ?: return
        val data = (state as? ExpenseState.Ready)?.data ?: return
        if (saving) return
        current.problem()?.let { problem ->
            messageChannel.trySend(problem)
            return
        }
        val entry = current.toTransaction()
        val original = current.original
        if (YearLock.isReadOnly(entry.date)) {
            messageChannel.trySend(YearLock.notice(entry.date.year))
            return
        }
        // Each year has its own tab, and an entry stays in the one it's in.
        val year = original?.date?.year ?: entry.date.year
        if (entry.date.year != year) {
            messageChannel.trySend("An entry can't move to another year here. Change its date in the sheet.")
            return
        }
        saving = true
        viewModelScope.launch {
            try {
                val repo = repository(year)
                if (original == null) repo.add(entry, data.modes, data.categories) else repo.update(original, entry)
                draft = null
                month = YearMonth.from(entry.date)
                messageChannel.send(
                    if (original == null) "Added ${formatMoney(entry.amount)} · ${entry.category} ✓" else "Entry updated ✓"
                )
                // It's in the sheet now, so a failure from here on isn't "not saved".
                try {
                    state = ExpenseState.Ready(repo.load())
                    error = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = "$SAVED_NOT_REFRESHED ${describe(e)}"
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

    private suspend fun repository(year: Int): ExpenseRepository {
        val token = googleAuth.accessToken() ?: throw SignInNeededException()
        return ExpenseRepository(SheetsApi(token, ExpenseConfig.SPREADSHEET_ID), year)
    }

    private fun describe(e: Exception): String = friendlyMessage(
        e,
        getApplication<Application>().packageName,
        tabName = ExpenseConfig.tabName(month.year),
        idSetting = "ExpenseConfig.SPREADSHEET_ID",
    )
}
