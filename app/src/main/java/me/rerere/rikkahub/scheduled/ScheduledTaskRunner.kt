package me.rerere.rikkahub.scheduled

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.log.AppLog
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

/**
 * 到点执行一条定时任务：把 prompt 当作用户消息发进会话，等这一轮跑完，把结果写进运行记录。
 *
 * 跟 Kelivo 一样不做「提前预生成」：到点直接发，模型怎么回就怎么记。
 * 任务自己不是 headless 会话——它在普通会话里跑，用户点开就能接着聊；需要审批的工具会停在
 * 等待审批，这一轮按 awaiting_approval 记失败，提示去会话里批。
 */
class ScheduledTaskRunner(
    private val repository: ScheduledTaskRepository,
    private val conversationRepository: ConversationRepository,
    private val chatService: ChatService,
    private val settingsStore: SettingsStore,
) {

    private enum class TurnOutcome { COMPLETED, AWAITING_APPROVAL, TIMEOUT }

    suspend fun execute(task: ScheduledTask, scheduledForMs: Long) {
        var run = ScheduledTaskRun(
            id = Uuid.random().toString(),
            taskId = task.id,
            startedAtMs = System.currentTimeMillis(),
            status = ScheduledTaskRunStatus.RUNNING,
            scheduledForMs = scheduledForMs,
        )
        repository.insertRun(run)
        try {
            val conversationId = prepareConversation(task)
            run = run.copy(conversationId = conversationId.toString())
            repository.finishRun(run)

            val baselineNodes = chatService.getConversation(conversationId)?.messageNodes?.size ?: 0
            chatService.sendMessage(conversationId, listOf(UIMessagePart.Text(task.prompt)))
            when (awaitTurn(conversationId, baselineNodes)) {
                TurnOutcome.COMPLETED -> {
                    val reply = lastAssistantText(conversationId)
                    run = if (reply.isBlank()) {
                        run.copy(
                            status = ScheduledTaskRunStatus.FAILED,
                            finishedAtMs = System.currentTimeMillis(),
                            error = "no_output",
                        )
                    } else {
                        run.copy(
                            status = ScheduledTaskRunStatus.COMPLETED,
                            finishedAtMs = System.currentTimeMillis(),
                            preview = reply.take(PREVIEW_CHARS),
                        )
                    }
                }

                TurnOutcome.AWAITING_APPROVAL -> {
                    run = run.copy(
                        status = ScheduledTaskRunStatus.FAILED,
                        finishedAtMs = System.currentTimeMillis(),
                        error = "awaiting_approval",
                    )
                }

                TurnOutcome.TIMEOUT -> {
                    runCatching { chatService.stopGeneration(conversationId) }
                    run = run.copy(
                        status = ScheduledTaskRunStatus.FAILED,
                        finishedAtMs = System.currentTimeMillis(),
                        error = "execution_timeout",
                    )
                }
            }
        } catch (e: CancellationException) {
            repository.finishRun(
                run.copy(
                    status = ScheduledTaskRunStatus.INTERRUPTED,
                    finishedAtMs = System.currentTimeMillis(),
                    error = "cancelled",
                )
            )
            throw e
        } catch (t: Throwable) {
            AppLog.w(TAG, "scheduled task ${task.id} failed", t)
            run = run.copy(
                status = ScheduledTaskRunStatus.FAILED,
                finishedAtMs = System.currentTimeMillis(),
                error = t.message?.take(300) ?: t::class.simpleName,
            )
        }
        repository.finishRun(run)
    }

    /** 新对话就建一个（标题用任务名）；接续就校验那个会话还在。 */
    private suspend fun prepareConversation(task: ScheduledTask): Uuid = when (task.mode) {
        ScheduledTaskMode.NEW_CHAT -> {
            val assistant = settingsStore.settingsFlow.value.assistants
                .firstOrNull { it.id == task.assistantId }
                ?: error("assistant_missing")
            val conversation = Conversation.ofId(
                id = Uuid.random(),
                assistantId = assistant.id,
                newConversation = true,
            ).copy(title = task.name.ifBlank { "定时任务" })
            conversationRepository.insertConversation(conversation)
            conversation.id
        }

        ScheduledTaskMode.FOLLOW_UP -> {
            val id = task.conversationId
                ?.let { raw -> runCatching { Uuid.parse(raw) }.getOrNull() }
                ?: error("conversation_missing")
            if (conversationRepository.getConversationById(id) == null) error("conversation_missing")
            id
        }
    }

    /**
     * 等这一轮结束。
     *
     * 不能只等 job 变成 null：发出去的那一刻 job 可能还没挂上，`first { it == null }` 会立刻返回。
     * 所以要么看到过 job 在跑再等它停下，要么会话里已经多出一条助手回复。
     */
    private suspend fun awaitTurn(conversationId: Uuid, baselineNodes: Int): TurnOutcome {
        val outcome = withTimeoutOrNull(ScheduledTaskLimits.RUN_TIMEOUT_MS) {
            var sawGenerating = false
            while (true) {
                val generating = chatService.getGenerationJobStateFlow(conversationId).first()?.isActive == true
                if (generating) sawGenerating = true
                val conversation = chatService.getConversation(conversationId)
                if (!generating) {
                    if (conversation?.isAwaitingToolApproval == true) {
                        return@withTimeoutOrNull TurnOutcome.AWAITING_APPROVAL
                    }
                    val newAssistant = conversation?.messageNodes
                        .orEmpty()
                        .drop(baselineNodes)
                        .any { node ->
                            node.messages.getOrNull(node.selectIndex)?.role == MessageRole.ASSISTANT
                        }
                    if (newAssistant || sawGenerating) return@withTimeoutOrNull TurnOutcome.COMPLETED
                }
                delay(POLL_INTERVAL_MS)
            }
            @Suppress("UNREACHABLE_CODE")
            TurnOutcome.TIMEOUT
        }
        return outcome ?: TurnOutcome.TIMEOUT
    }

    private suspend fun lastAssistantText(conversationId: Uuid): String {
        val conversation = chatService.getConversation(conversationId) ?: return ""
        val messages = conversation.messageNodes.mapNotNull { node -> node.messages.getOrNull(node.selectIndex) }
        val lastAssistant = messages.lastOrNull { it.role == MessageRole.ASSISTANT } ?: return ""
        return lastAssistant.parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    }

    private companion object {
        const val TAG = "ScheduledTaskRunner"
        const val POLL_INTERVAL_MS = 400L
        const val PREVIEW_CHARS = 1000
    }
}
