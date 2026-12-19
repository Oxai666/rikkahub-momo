package me.rerere.rikkahub.scheduled

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.uuid.Uuid

/** 定时任务把这条消息发到哪。 */
@Serializable
enum class ScheduledTaskMode {
    /** 到点新建一个会话，把 prompt 当作第一条用户消息发出去 */
    @SerialName("new_chat")
    NEW_CHAT,

    /** 到点往已有会话里接着发一条，触发那个会话继续生成 */
    @SerialName("follow_up")
    FOLLOW_UP,
    ;

    val wire: String get() = name.lowercase()

    companion object {
        fun fromWire(value: String?): ScheduledTaskMode =
            entries.firstOrNull { it.wire == value } ?: NEW_CHAT
    }
}

/** 任务重复方式，由 [ScheduledTask.weekdays] 与 [ScheduledTask.onceDate] 推出来，不单独存。 */
enum class ScheduledTaskRepeat { ONCE, DAILY, WEEKDAYS, CUSTOM }

/**
 * 一条定时任务。时间按设备本地时区算（跟 Kelivo 一样：日历日期不带时区偏移）。
 *
 * - [onceDate] 不为空 = 一次性任务，只在那个日期跑一次，然后 `exhausted`；
 * - 否则按 [weekdays]（ISO：1=周一 … 7=周日）循环，[startDate] / [endDate] 圈可用范围。
 */
@Serializable
data class ScheduledTask(
    val id: String = Uuid.random().toString(),
    val name: String = "",
    val prompt: String = "",
    val assistantId: Uuid,
    val hour: Int = 8,
    val minute: Int = 0,
    val weekdays: Set<Int> = ALL_DAYS,
    val enabled: Boolean = true,
    val mode: ScheduledTaskMode = ScheduledTaskMode.NEW_CHAT,
    /** [ScheduledTaskMode.FOLLOW_UP] 用：要接续的会话 id（Uuid 字符串） */
    val conversationId: String? = null,
    /** 一次性任务的日期（YYYY-MM-DD） */
    val onceDate: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    /** 下一次触发的时间戳；由 [ScheduledTaskRepository] 算好落盘，系统闹钟照它设 */
    val nextRunAtMs: Long? = null,
    /** 没有下一次触发了（一次性跑完 / 超出 endDate） */
    val exhausted: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val repeat: ScheduledTaskRepeat
        get() = when {
            !onceDate.isNullOrBlank() -> ScheduledTaskRepeat.ONCE
            weekdays.size == 7 -> ScheduledTaskRepeat.DAILY
            weekdays == WEEKDAYS_ONLY -> ScheduledTaskRepeat.WEEKDAYS
            else -> ScheduledTaskRepeat.CUSTOM
        }

    val onceLocalDate: LocalDate? get() = parseScheduledDate(onceDate)
    val startLocalDate: LocalDate? get() = parseScheduledDate(startDate)
    val endLocalDate: LocalDate? get() = parseScheduledDate(endDate)

    companion object {
        val ALL_DAYS: Set<Int> = (1..7).toSet()
        val WEEKDAYS_ONLY: Set<Int> = (1..5).toSet()
    }
}

/** 调度数学用到的日期解析：非法日期当没填。 */
fun parseScheduledDate(raw: String?): LocalDate? =
    raw?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** 存盘格式：YYYY-MM-DD（只有日期，不带时区，跟设备本地时间走）。 */
fun formatScheduledDate(date: LocalDate): String = date.toString()

/** 一次运行的结局。 */
enum class ScheduledTaskRunStatus(val wire: String) {
    RUNNING("running"),
    COMPLETED("completed"),
    FAILED("failed"),
    INTERRUPTED("interrupted"),
    ;

    companion object {
        fun fromWire(value: String?): ScheduledTaskRunStatus =
            entries.firstOrNull { it.wire == value } ?: FAILED
    }
}

/** 一次运行的记录（最多留最近 20 条，跟 Kelivo 一样）。 */
data class ScheduledTaskRun(
    val id: String,
    val taskId: String,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null,
    val status: ScheduledTaskRunStatus = ScheduledTaskRunStatus.RUNNING,
    val scheduledForMs: Long? = null,
    val conversationId: String? = null,
    val preview: String? = null,
    val error: String? = null,
)

/** 保存前校验返回的错误码；文案在 UI 侧翻。 */
enum class ScheduledTaskError {
    NAME_BLANK,
    NAME_TOO_LONG,
    PROMPT_BLANK,
    PROMPT_TOO_LONG,
    INVALID_TIME,
    NO_WEEKDAYS,
    INVALID_WEEKDAY,
    MISSING_CONVERSATION,
    INVALID_CONVERSATION,
    INVALID_DATE,
    INVALID_DATE_RANGE,
    SCHEDULE_ENDED,
}

object ScheduledTaskLimits {
    const val MAX_NAME_CHARS = 100
    const val MAX_PROMPT_CHARS = 32_000
    const val KEEP_RUNS_PER_TASK = 20
    const val RUN_TIMEOUT_MS = 10 * 60_000L
}

/**
 * 保存前的校验（纯函数，可单测）。
 *
 * `enabled` 的任务必须至少还有一次触发（否则保存后就成了永远不跑的开关，
 * 用户还以为开着）——跟 Kelivo 的 `schedule_ended` 一个意思。
 */
fun validateScheduledTask(task: ScheduledTask, nowMs: Long = System.currentTimeMillis()): ScheduledTaskError? {
    val name = task.name.trim()
    if (name.isEmpty()) return ScheduledTaskError.NAME_BLANK
    if (name.length > ScheduledTaskLimits.MAX_NAME_CHARS) return ScheduledTaskError.NAME_TOO_LONG
    if (task.prompt.trim().isEmpty()) return ScheduledTaskError.PROMPT_BLANK
    if (task.prompt.length > ScheduledTaskLimits.MAX_PROMPT_CHARS) return ScheduledTaskError.PROMPT_TOO_LONG
    if (task.hour !in 0..23 || task.minute !in 0..59) return ScheduledTaskError.INVALID_TIME
    if (task.onceDate.isNullOrBlank()) {
        if (task.weekdays.isEmpty()) return ScheduledTaskError.NO_WEEKDAYS
        if (task.weekdays.any { it !in 1..7 }) return ScheduledTaskError.INVALID_WEEKDAY
    }
    if (task.mode == ScheduledTaskMode.FOLLOW_UP) {
        val raw = task.conversationId?.trim().orEmpty()
        if (raw.isEmpty()) return ScheduledTaskError.MISSING_CONVERSATION
        if (runCatching { Uuid.parse(raw) }.isFailure) return ScheduledTaskError.INVALID_CONVERSATION
    }
    for (raw in listOfNotNull(task.onceDate, task.startDate, task.endDate)) {
        if (raw.isNotBlank() && parseScheduledDate(raw) == null) return ScheduledTaskError.INVALID_DATE
    }
    val start = task.startLocalDate
    val end = task.endLocalDate
    if (start != null && end != null && start.isAfter(end)) return ScheduledTaskError.INVALID_DATE_RANGE
    val once = task.onceLocalDate
    if (once != null) {
        if (start != null && once.isBefore(start)) return ScheduledTaskError.INVALID_DATE_RANGE
        if (end != null && once.isAfter(end)) return ScheduledTaskError.INVALID_DATE_RANGE
    }
    if (task.enabled && ScheduledTaskTime.next(task, nowMs) == null) return ScheduledTaskError.SCHEDULE_ENDED
    return null
}
