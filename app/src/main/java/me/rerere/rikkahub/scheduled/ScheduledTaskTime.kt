package me.rerere.rikkahub.scheduled

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 定时任务的时间计算（纯函数，本地时区的墙上时间，照 Kelivo 的 ScheduleTime 搬）。
 *
 * 夏令时：重叠的时刻用较早的那个偏移只跑一次，跳过的时刻顺延到跳完之后。
 */
object ScheduledTaskTime {

    private val displayFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    /**
     * [afterMs] 之后（严格晚于）的第一次触发时间戳；没有下一次返回 null。
     *
     * @param weekdays ISO 星期，1=周一 … 7=周日
     */
    fun next(
        hour: Int,
        minute: Int,
        weekdays: Set<Int>,
        afterMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        onceDate: LocalDate? = null,
        startDate: LocalDate? = null,
        endDate: LocalDate? = null,
    ): Long? {
        if (hour !in 0..23 || minute !in 0..59) return null
        val today = Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDate()

        fun occurrence(date: LocalDate): Long =
            date.atTime(LocalTime.of(hour, minute)).atZone(zone)
                .withEarlierOffsetAtOverlap()
                .toInstant()
                .toEpochMilli()

        if (onceDate != null) {
            if (startDate != null && onceDate.isBefore(startDate)) return null
            if (endDate != null && onceDate.isAfter(endDate)) return null
            return occurrence(onceDate).takeIf { it > afterMs }
        }
        if (weekdays.isEmpty() || weekdays.any { it !in 1..7 }) return null

        val firstDate = if (startDate != null && startDate.isAfter(today)) startDate else today
        for (offset in 0L..7L) {
            val date = firstDate.plusDays(offset)
            if (endDate != null && date.isAfter(endDate)) return null
            if (date.dayOfWeek.value !in weekdays) continue
            val candidate = occurrence(date)
            if (candidate > afterMs) return candidate
        }
        return null
    }

    fun next(
        task: ScheduledTask,
        afterMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? = next(
        hour = task.hour,
        minute = task.minute,
        weekdays = task.weekdays,
        afterMs = afterMs,
        zone = zone,
        onceDate = task.onceLocalDate,
        startDate = task.startLocalDate,
        endDate = task.endLocalDate,
    )

    /** `MM-dd HH:mm`，给界面显示「下次运行」用。 */
    fun formatTrigger(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).format(displayFormat)
}
