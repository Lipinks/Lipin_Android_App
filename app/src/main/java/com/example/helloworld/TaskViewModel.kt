package com.example.helloworld

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

sealed interface TaskState {
    data object Loading : TaskState
    data class Failed(val message: String) : TaskState
    data class Ready(val data: TaskData) : TaskState
}

/** The day's form: what you did, and which task it was. */
data class TaskDraft(
    val date: LocalDate,
    val remarks: String,
    /** An existing task, or null while creating a new one. */
    val selected: String?,
    val creatingNew: Boolean,
    val newName: String,
    val newColor: Color,
    /** The "No work" box: the day goes to that task, whatever is [selected]. */
    val noWork: Boolean = false,
)

/** What the Tasks tab shows. */
enum class TaskView { DAY, ANALYTICS }

/** Loads a year's Daily Tasks tab and saves a day's remarks and task. */
class TaskViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf<TaskState>(TaskState.Loading)
        private set
    var date by mutableStateOf(SheetConfig.logicalToday())
        private set
    var draft by mutableStateOf<TaskDraft?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    /** While the "No work" days are being moved in the sheet. */
    var moving by mutableStateOf(false)
        private set
    private var leftUntil by mutableStateOf(AppSettings.noWorkLeftUntil(application))
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The month the analytics show, or null for the whole year. */
    var analyticsMonth by mutableStateOf<YearMonth?>(null)
        private set

    fun selectAnalyticsMonth(month: YearMonth?) { analyticsMonth = month }

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private val googleAuth = GoogleAuth(application)
    private var loadJob: Job? = null

    private val data: TaskData? get() = (state as? TaskState.Ready)?.data

    val status: DayStatus? get() = data?.status(date)

    /** The task you've picked (or are creating), or null if none yet. */
    val choice: TaskChoice?
        get() {
            val d = draft ?: return null
            if (d.noWork) return data?.noWorkChoice()
            if (!d.creatingNew) return d.selected?.let { TaskChoice.Existing(it) }
            val name = d.newName.trim().takeIf { it.isNotEmpty() } ?: return null
            // Typing an existing task's name picks that task instead of making a duplicate.
            val existing = data?.tasks?.firstOrNull { it.task.equals(name, ignoreCase = true) }
            return if (existing != null) TaskChoice.Existing(existing.task) else TaskChoice.New(name, d.newColor)
        }

    /** What saving will do with the task, for the preview, or null if the task won't change. */
    val plan: TaskPlan?
        get() {
            val data = data ?: return null
            val row = data.row(date) ?: return null
            val choice = choice ?: return null
            return when (status) {
                DayStatus.New -> data.plan(row.row, choice)
                DayStatus.Latest -> if (choice.name != data.blockAt(row.row)?.task) data.plan(row.row, choice) else null
                else -> null
            }
        }

    val isDirty: Boolean
        get() {
            val d = draft ?: return false
            val row = data?.row(date) ?: return false
            val remarksChanged = d.remarks != row.remarks
            val taskChanged = status == DayStatus.Latest && plan != null
            val newTaskTyped = status == DayStatus.New && d.creatingNew && d.newName.isNotBlank()
            return remarksChanged || taskChanged || newTaskTyped
        }

    val canSave: Boolean
        get() {
            val d = draft ?: return false
            val row = data?.row(date) ?: return false
            if (d.remarks.isBlank() || saving || moving || readOnly) return false
            return when (status) {
                DayStatus.New -> choice != null
                DayStatus.Latest -> choice != null && (d.remarks != row.remarks || plan != null)
                DayStatus.Past -> d.remarks != row.remarks
                else -> false
            }
        }

    /**
     * Reads the tab again. The form is filled from it afresh, unless it holds something you typed
     * and [discard] is off: an untouched form must not keep older text than the sheet now has.
     */
    fun reload(discard: Boolean = false) {
        if (loadJob?.isActive == true) return
        refreshing = true
        val edited = isDirty && !discard
        val year = date.year
        readYear = year
        loadJob = viewModelScope.launch {
            try {
                val fresh = repository(year).load()
                state = TaskState.Ready(fresh)
                error = null
                if (draft?.date != date || !edited) resetDraft(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (state is TaskState.Ready) error = describe(e) else state = TaskState.Failed(describe(e))
            } finally {
                refreshing = false
            }
        }
    }

    /** The year whose tab was last asked for, for when there's no tab on screen to tell it by (it may be missing). */
    private var readYear: Int? = null

    fun showDate(newDate: LocalDate) {
        date = SheetConfig.clamp(newDate)
        val loaded = data?.year ?: readYear
        if (loaded != null && loaded != date.year) {
            // Another year's days are in that year's tab.
            loadJob?.cancel()
            analyticsMonth = null
            draft = null
            state = TaskState.Loading
            reload()
        } else {
            data?.let(::resetDraft)
        }
    }

    private var today = SheetConfig.logicalToday()

    /** You're back in the app: a form left on today, untouched, moves on to the new day once one has begun. */
    fun onAppResumed() {
        val now = SheetConfig.logicalToday()
        val wasOnToday = date == today
        today = now
        if (wasOnToday && date != now && !isDirty && state is TaskState.Ready) showDate(now)
    }

    fun showPreviousDay() = showDate(date.minusDays(1))
    fun showNextDay() = showDate(date.plusDays(1))

    /** The open day can only be viewed: its year is locked. */
    val readOnly: Boolean get() = YearLock.isReadOnly(date)

    private val lockNotice = LockNotice { messageChannel.trySend(it) }

    /** Says why nothing happens when a locked day is tapped. */
    fun sayLocked() = lockNotice.say(date.year)

    /** Whether this day's task can still be changed. */
    val canChangeTask: Boolean get() = !readOnly && (status == DayStatus.New || status == DayStatus.Latest)

    /** Typing "No work" ticks the box, and taking those words out unticks it. */
    fun updateRemarks(text: String) {
        if (readOnly) return sayLocked()
        val d = draft ?: return
        val says = NoWork.isMentionedIn(text)
        val changed = canChangeTask && says != NoWork.isMentionedIn(d.remarks)
        draft = d.copy(remarks = text, noWork = if (changed) says else d.noWork)
    }

    /** The "No work" box. Ticking it fills in empty remarks too, so one tap is enough to save. */
    fun setNoWork(noWork: Boolean) {
        val d = draft ?: return
        if (!canChangeTask) return
        val remarks = when {
            noWork && d.remarks.isBlank() -> NoWork.TASK
            !noWork && NoWork.isTask(d.remarks) -> ""
            else -> d.remarks
        }
        draft = d.copy(noWork = noWork, remarks = remarks)
    }

    /** The task list is frozen while the "No work" box is ticked. */
    fun selectTask(name: String) { draft = draft?.let { if (it.noWork || readOnly) it else it.copy(selected = name, creatingNew = false) } }
    fun startNewTask() { draft = draft?.let { if (it.noWork || readOnly) it else it.copy(creatingNew = true, selected = null) } }
    fun updateNewName(text: String) { draft = draft?.copy(newName = text) }
    fun pickColor(color: Color) { draft = draft?.copy(newColor = color) }

    fun save() {
        val d = draft ?: return
        val status = status ?: return
        val row = data?.row(date) ?: return
        if (!canSave) return
        val choice = choice
        val forDate = date
        saving = true
        viewModelScope.launch {
            try {
                val repo = repository(forDate.year)
                val done = repo.save(forDate, d.remarks.trim(), choice, status, row.remarks)
                messageChannel.send(
                    when (done) {
                        is TaskPlan.Continue -> "Saved · ${done.name}, day ${done.count} (merged with the day before) ✓"
                        is TaskPlan.Resume -> "Saved · ${done.name} again, day ${done.count} ✓"
                        is TaskPlan.Start -> "Saved · new task ${done.name}, day 1 ✓"
                        null -> "Remarks saved ✓"
                    }
                )
                showAfterSaving(repo) { fresh -> if (date == forDate) resetDraft(fresh) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Not saved. ${describe(e)}")
            } finally {
                saving = false
            }
        }
    }

    /**
     * Reads the tab again after a change that's already in the sheet. If that read fails the change
     * still stands, so it's never reported as "not saved": the page says it couldn't refresh.
     */
    private suspend fun showAfterSaving(repo: TaskRepository, then: (TaskData) -> Unit) {
        try {
            val fresh = repo.load()
            state = TaskState.Ready(fresh)
            error = null
            then(fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "$SAVED_NOT_REFRESHED ${describe(e)}"
        }
    }

    /**
     * Days that say "No work" but are under another task, unless you chose to leave them. None in
     * a locked year: moving them would change days that can only be viewed.
     */
    val misplacedNoWork: List<TaskRow>
        get() = data?.takeUnless { tab -> tab.year?.let(YearLock::isClosed) == true }?.misplacedNoWork(leftUntil).orEmpty()

    /** Moves those days to the task "No work" in the sheet, and puts the day counts right. */
    fun moveNoWork() {
        if (moving || saving) return
        moving = true
        viewModelScope.launch {
            try {
                val repo = repository(date.year)
                val moved = repo.moveNoWork(leftUntil)
                messageChannel.send(if (moved == 1) "1 day moved to No work ✓" else "$moved days moved to No work ✓")
                val edited = isDirty
                showAfterSaving(repo) { fresh -> if (!edited) resetDraft(fresh) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Not moved. ${describe(e)}")
            } finally {
                moving = false
            }
        }
    }

    fun leaveNoWork() {
        val last = misplacedNoWork.lastOrNull()?.date?.toEpochDay() ?: return
        AppSettings.setNoWorkLeftUntil(getApplication(), last)
        leftUntil = last
    }

    /**
     * Fills the form from the sheet: the day's remarks and task, or for a new day the task you last
     * worked on.
     */
    private fun resetDraft(data: TaskData) {
        val row = data.row(date)
        val own = row?.let { data.blockAt(it.row) }
        // "No work" has its own box, so the list keeps the last real task ready.
        val lastTask = row?.let { r -> data.blocks.filter { it.start <= r.row && !NoWork.isTask(it.task) }.maxByOrNull { it.end }?.task }
        val usedColors = data.tasks.mapNotNull { it.color }.toSet()
        draft = TaskDraft(
            date = date,
            remarks = row?.remarks.orEmpty(),
            selected = own?.task?.takeUnless(NoWork::isTask) ?: lastTask,
            creatingNew = false,
            newName = "",
            newColor = TASK_COLORS.firstOrNull { it !in usedColors } ?: TASK_COLORS.first(),
            noWork = if (own != null) NoWork.isTask(own.task) else NoWork.isMentionedIn(row?.remarks.orEmpty()),
        )
    }

    private suspend fun repository(year: Int): TaskRepository {
        val token = googleAuth.accessToken() ?: throw SignInNeededException()
        return TaskRepository(SheetsApi(token, TaskConfig.SPREADSHEET_ID), year)
    }

    private fun describe(e: Exception): String = friendlyMessage(
        e,
        getApplication<Application>().packageName,
        tabName = TaskConfig.tabName(date.year),
        idSetting = "TaskConfig.SPREADSHEET_ID",
    )
}
