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
)

/** What the Tasks tab shows. */
enum class TaskView { DAY, ANALYTICS }

/** Loads the Daily Tasks 2026 tab and saves a day's remarks and task. */
class TaskViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf<TaskState>(TaskState.Loading)
        private set
    var date by mutableStateOf(SheetConfig.logicalToday())
        private set
    var draft by mutableStateOf<TaskDraft?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The day form or the days-per-task analytics. */
    var view by mutableStateOf(TaskView.DAY)
        private set

    /** The month the analytics show, or null for the whole year. */
    var analyticsMonth by mutableStateOf<YearMonth?>(null)
        private set

    fun selectView(newView: TaskView) { view = newView }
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
            if (d.remarks.isBlank() || saving) return false
            return when (status) {
                DayStatus.New -> choice != null
                DayStatus.Latest -> choice != null && (d.remarks != row.remarks || plan != null)
                DayStatus.Past -> d.remarks != row.remarks
                else -> false
            }
        }

    fun reload() {
        if (loadJob?.isActive == true) return
        refreshing = true
        loadJob = viewModelScope.launch {
            try {
                val fresh = repository().load()
                state = TaskState.Ready(fresh)
                error = null
                if (draft?.date != date) resetDraft(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (state is TaskState.Ready) error = describe(e) else state = TaskState.Failed(describe(e))
            } finally {
                refreshing = false
            }
        }
    }

    fun showDate(newDate: LocalDate) {
        date = SheetConfig.clamp(newDate)
        data?.let(::resetDraft)
    }

    fun showPreviousDay() = showDate(date.minusDays(1))
    fun showNextDay() = showDate(date.plusDays(1))

    fun updateRemarks(text: String) { draft = draft?.copy(remarks = text) }
    fun selectTask(name: String) { draft = draft?.copy(selected = name, creatingNew = false) }
    fun startNewTask() { draft = draft?.copy(creatingNew = true, selected = null) }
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
                val repo = repository()
                val done = repo.save(forDate, d.remarks.trim(), choice, status, row.remarks)
                messageChannel.send(
                    when (done) {
                        is TaskPlan.Continue -> "Saved · ${done.name}, day ${done.count} (merged with the day before) ✓"
                        is TaskPlan.Resume -> "Saved · ${done.name} again, day ${done.count} ✓"
                        is TaskPlan.Start -> "Saved · new task ${done.name}, day 1 ✓"
                        null -> "Remarks saved ✓"
                    }
                )
                val fresh = repo.load()
                state = TaskState.Ready(fresh)
                if (date == forDate) resetDraft(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messageChannel.send("Not saved. ${describe(e)}")
            } finally {
                saving = false
            }
        }
    }

    /** Fills the form from the sheet: the day's remarks and task, or for a new day the day before's task. */
    private fun resetDraft(data: TaskData) {
        val row = data.row(date)
        val own = row?.let { data.blockAt(it.row) }
        val suggested = own?.task ?: row?.let { data.blockAt(it.row - 1)?.task }
        val usedColors = data.tasks.mapNotNull { it.color }.toSet()
        draft = TaskDraft(
            date = date,
            remarks = row?.remarks.orEmpty(),
            selected = suggested,
            creatingNew = false,
            newName = "",
            newColor = TASK_COLORS.firstOrNull { it !in usedColors } ?: TASK_COLORS.first(),
        )
    }

    private suspend fun repository(): TaskRepository {
        val token = googleAuth.accessToken() ?: throw SignInNeededException()
        return TaskRepository(SheetsApi(token, TaskConfig.SPREADSHEET_ID))
    }

    private fun describe(e: Exception): String = friendlyMessage(
        e,
        getApplication<Application>().packageName,
        tabName = TaskConfig.TAB_NAME,
        idSetting = "TaskConfig.SPREADSHEET_ID",
    )
}
