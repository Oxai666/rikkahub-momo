package me.rerere.rikkahub.scheduled.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.rerere.rikkahub.scheduled.ScheduledTask
import me.rerere.rikkahub.scheduled.ScheduledTaskMode
import me.rerere.rikkahub.scheduled.ScheduledTaskRun
import me.rerere.rikkahub.scheduled.ScheduledTaskRunStatus
import kotlin.uuid.Uuid

/**
 * 定时任务（Room 行）。
 *
 * weekdays 存成 `1,2,3` 这样的 CSV；日期都存 `YYYY-MM-DD` 字符串，跟设备本地时区走。
 * [nextRunAtMs] 存的是算好的下一次触发，接收器靠它校验是不是过期闹钟。
 */
@Entity(tableName = "scheduled_tasks")
data class ScheduledTaskEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "prompt")
    val prompt: String,

    @ColumnInfo(name = "assistant_id")
    val assistantId: String,

    @ColumnInfo(name = "hour")
    val hour: Int,

    @ColumnInfo(name = "minute")
    val minute: Int,

    @ColumnInfo(name = "weekdays")
    val weekdays: String,

    @ColumnInfo(name = "enabled")
    val enabled: Boolean,

    @ColumnInfo(name = "mode")
    val mode: String,

    @ColumnInfo(name = "conversation_id")
    val conversationId: String? = null,

    @ColumnInfo(name = "once_date")
    val onceDate: String? = null,

    @ColumnInfo(name = "start_date")
    val startDate: String? = null,

    @ColumnInfo(name = "end_date")
    val endDate: String? = null,

    @ColumnInfo(name = "next_run_at_ms")
    val nextRunAtMs: Long? = null,

    @ColumnInfo(name = "exhausted")
    val exhausted: Boolean = false,

    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,

    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
)

/** 一次运行记录。每个任务最多留最近 [me.rerere.rikkahub.scheduled.ScheduledTaskLimits.KEEP_RUNS_PER_TASK] 条。 */
@Entity(
    tableName = "scheduled_task_runs",
    indices = [Index(name = "idx_scheduled_runs_task", value = ["task_id", "started_at_ms"])],
)
data class ScheduledTaskRunEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "task_id")
    val taskId: String,

    @ColumnInfo(name = "started_at_ms")
    val startedAtMs: Long,

    @ColumnInfo(name = "finished_at_ms")
    val finishedAtMs: Long? = null,

    @ColumnInfo(name = "status")
    val status: String,

    @ColumnInfo(name = "scheduled_for_ms")
    val scheduledForMs: Long? = null,

    @ColumnInfo(name = "conversation_id")
    val conversationId: String? = null,

    @ColumnInfo(name = "preview")
    val preview: String? = null,

    @ColumnInfo(name = "error")
    val error: String? = null,
)

internal fun ScheduledTaskEntity.toTask(): ScheduledTask = ScheduledTask(
    id = id,
    name = name,
    prompt = prompt,
    assistantId = runCatching { Uuid.parse(assistantId) }.getOrNull() ?: Uuid.random(),
    hour = hour,
    minute = minute,
    weekdays = weekdays.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(),
    enabled = enabled,
    mode = ScheduledTaskMode.fromWire(mode),
    conversationId = conversationId,
    onceDate = onceDate,
    startDate = startDate,
    endDate = endDate,
    nextRunAtMs = nextRunAtMs,
    exhausted = exhausted,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

internal fun ScheduledTask.toEntity(): ScheduledTaskEntity = ScheduledTaskEntity(
    id = id,
    name = name,
    prompt = prompt,
    assistantId = assistantId.toString(),
    hour = hour,
    minute = minute,
    weekdays = weekdays.sorted().joinToString(","),
    enabled = enabled,
    mode = mode.wire,
    conversationId = conversationId,
    onceDate = onceDate,
    startDate = startDate,
    endDate = endDate,
    nextRunAtMs = nextRunAtMs,
    exhausted = exhausted,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
)

internal fun ScheduledTaskRunEntity.toRun(): ScheduledTaskRun = ScheduledTaskRun(
    id = id,
    taskId = taskId,
    startedAtMs = startedAtMs,
    finishedAtMs = finishedAtMs,
    status = ScheduledTaskRunStatus.fromWire(status),
    scheduledForMs = scheduledForMs,
    conversationId = conversationId,
    preview = preview,
    error = error,
)

internal fun ScheduledTaskRun.toEntity(): ScheduledTaskRunEntity = ScheduledTaskRunEntity(
    id = id,
    taskId = taskId,
    startedAtMs = startedAtMs,
    finishedAtMs = finishedAtMs,
    status = status.wire,
    scheduledForMs = scheduledForMs,
    conversationId = conversationId,
    preview = preview,
    error = error,
)
