package me.rerere.rikkahub.scheduled.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.scheduled.ScheduledTask
import me.rerere.rikkahub.scheduled.ScheduledTaskError
import me.rerere.rikkahub.scheduled.ScheduledTaskRepository
import me.rerere.rikkahub.scheduled.ScheduledTaskRun
import me.rerere.rikkahub.scheduled.ScheduledTaskRunner
import me.rerere.rikkahub.scheduled.ScheduledTaskScheduler
import me.rerere.rikkahub.scheduled.validateScheduledTask

class ScheduledTasksViewModel(
    private val repository: ScheduledTaskRepository,
    private val runner: ScheduledTaskRunner,
    private val scheduler: ScheduledTaskScheduler,
    private val settingsStore: SettingsStore,
    private val conversationRepository: ConversationRepository,
) : ViewModel() {

    val tasks: StateFlow<List<ScheduledTask>> = repository.observeTasks().stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    val assistants: StateFlow<List<Assistant>> = settingsStore.settingsFlow
        .map { it.assistants }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun observeRuns(taskId: String): Flow<List<ScheduledTaskRun>> = repository.observeRuns(taskId)

    fun canScheduleExact(): Boolean = scheduler.canScheduleExact()

    suspend fun getTask(id: String): ScheduledTask? = repository.getTask(id)

    suspend fun recentConversations(): List<Conversation> =
        conversationRepository.getRecentConversations(30)

    /** 校验 + 落盘 + 重设闹钟；不合规返回错误码，让界面提示。 */
    suspend fun save(task: ScheduledTask): ScheduledTaskError? {
        val error = validateScheduledTask(task)
        if (error != null) return error
        repository.save(task)
        return null
    }

    fun setEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { repository.setEnabled(id, enabled) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }

    /** 手动跑一次：不改计划本身（下一次触发还是原来的），只多一条运行记录。 */
    fun runNow(task: ScheduledTask) {
        viewModelScope.launch { runner.execute(task, System.currentTimeMillis()) }
    }
}
