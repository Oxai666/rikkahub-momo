package me.rerere.rikkahub.scheduled

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid

/**
 * 定时任务的时间计算，照着 Kelivo 的 ScheduleTimeTest 搬过来的用例
 * （本地墙上时间、夏令时、一次性、生效日期范围）。
 */
class ScheduledTaskTimeTest {

    private val daily = (1..7).toSet()

    private fun next(
        hour: Int,
        minute: Int,
        now: String,
        zone: String,
        days: Set<Int> = daily,
    ): String = Instant.ofEpochMilli(
        ScheduledTaskTime.next(hour, minute, days, Instant.parse(now).toEpochMilli(), ZoneId.of(zone))!!
    ).toString()

    @Test
    fun `before and at the time pick the right day`() {
        assertEquals("2026-09-10T00:00:00Z", next(8, 0, "2026-09-09T23:59:00Z", "Asia/Shanghai"))
        assertEquals("2026-09-11T00:00:00Z", next(8, 0, "2026-09-10T00:00:00Z", "Asia/Shanghai"))
    }

    @Test
    fun `weekdays skip the weekend`() {
        assertEquals("2026-09-14T08:00:00Z", next(8, 0, "2026-09-11T08:01:00Z", "UTC", (1..5).toSet()))
    }

    @Test
    fun `spring gap moves forward and autumn overlap does not repeat`() {
        assertEquals("2026-03-08T10:30:00Z", next(2, 30, "2026-03-08T08:00:00Z", "America/Los_Angeles"))
        assertEquals("2026-11-01T08:30:00Z", next(1, 30, "2026-11-01T07:00:00Z", "America/Los_Angeles"))
        assertEquals("2026-11-02T09:30:00Z", next(1, 30, "2026-11-01T08:45:00Z", "America/Los_Angeles"))
    }

    @Test
    fun `timezone changes keep the local clock time`() {
        assertEquals("2026-09-10T15:00:00Z", next(8, 0, "2026-09-10T00:01:00Z", "America/Los_Angeles"))
        assertEquals("2026-09-11T00:00:00Z", next(8, 0, "2026-09-10T00:01:00Z", "Asia/Shanghai"))
    }

    @Test
    fun `invalid schedules have no next occurrence`() {
        assertNull(ScheduledTaskTime.next(24, 0, daily, 0))
        assertNull(ScheduledTaskTime.next(8, 60, daily, 0))
        assertNull(ScheduledTaskTime.next(8, 0, emptySet(), 0))
        assertNull(ScheduledTaskTime.next(8, 0, setOf(0), 0))
    }

    @Test
    fun `once has an explicit calendar date and never moves to tomorrow`() {
        val date = LocalDate.parse("2026-09-12")
        val due = Instant.parse("2026-09-12T08:00:00Z").toEpochMilli()
        assertEquals(
            due,
            ScheduledTaskTime.next(8, 0, daily, due - 1, ZoneId.of("UTC"), onceDate = date),
        )
        assertNull(ScheduledTaskTime.next(8, 0, daily, due, ZoneId.of("UTC"), onceDate = date))
        assertNull(ScheduledTaskTime.next(8, 0, daily, due + 86_400_000, ZoneId.of("UTC"), onceDate = date))
    }

    @Test
    fun `active dates include their boundaries and skip disallowed weekdays`() {
        val start = LocalDate.parse("2026-09-12")
        val end = LocalDate.parse("2026-09-14")
        val now = Instant.parse("2026-09-10T10:00:00Z").toEpochMilli()
        val monday = Instant.parse("2026-09-14T08:00:00Z").toEpochMilli()
        assertEquals(
            monday,
            ScheduledTaskTime.next(
                8, 0, (1..5).toSet(), now, ZoneId.of("UTC"), startDate = start, endDate = end
            ),
        )
        assertNull(
            ScheduledTaskTime.next(
                8, 0, (1..5).toSet(), monday, ZoneId.of("UTC"), startDate = start, endDate = end
            ),
        )
        assertNull(
            ScheduledTaskTime.next(
                8, 0, (1..5).toSet(), now, ZoneId.of("UTC"), startDate = start, endDate = start
            ),
        )
    }

    @Test
    fun `once still respects dst and local dates`() {
        val now = Instant.parse("2026-03-08T08:00:00Z").toEpochMilli()
        assertEquals(
            Instant.parse("2026-03-08T10:30:00Z").toEpochMilli(),
            ScheduledTaskTime.next(
                2, 30, daily, now, ZoneId.of("America/Los_Angeles"),
                onceDate = LocalDate.parse("2026-03-08"),
            ),
        )
    }

    @Test
    fun `reversed active dates have no next occurrence`() {
        assertNull(
            ScheduledTaskTime.next(
                8, 0, daily, 0,
                startDate = LocalDate.parse("2026-09-14"),
                endDate = LocalDate.parse("2026-09-12"),
            )
        )
    }

    // ---- 保存前校验 ----

    private fun task(
        name: String = "早报",
        prompt: String = "今天有什么新闻",
        hour: Int = 8,
        minute: Int = 0,
        weekdays: Set<Int> = daily,
        onceDate: String? = null,
    ) = ScheduledTask(
        name = name,
        prompt = prompt,
        assistantId = Uuid.random(),
        hour = hour,
        minute = minute,
        weekdays = weekdays,
        onceDate = onceDate,
    )

    @Test
    fun `validation rejects blank name and prompt`() {
        assertEquals(ScheduledTaskError.NAME_BLANK, validateScheduledTask(task(name = " ")))
        assertEquals(ScheduledTaskError.PROMPT_BLANK, validateScheduledTask(task(prompt = "")))
    }

    @Test
    fun `validation requires a weekday unless it is a once task`() {
        assertEquals(
            ScheduledTaskError.NO_WEEKDAYS,
            validateScheduledTask(task(weekdays = emptySet())),
        )
        assertNull(validateScheduledTask(task(weekdays = emptySet(), onceDate = "2099-01-01")))
    }

    @Test
    fun `validation rejects a once task whose date already passed`() {
        val now = Instant.parse("2026-09-10T00:00:00Z").toEpochMilli()
        assertEquals(
            ScheduledTaskError.SCHEDULE_ENDED,
            validateScheduledTask(task(onceDate = "2026-09-01"), nowMs = now),
        )
        assertNotNull(ScheduledTaskTime.next(task(onceDate = "2026-09-20"), now))
    }

    @Test
    fun `validation rejects follow up without a conversation`() {
        val followUp = task().copy(mode = ScheduledTaskMode.FOLLOW_UP, conversationId = null)
        assertEquals(ScheduledTaskError.MISSING_CONVERSATION, validateScheduledTask(followUp))
        val withId = followUp.copy(conversationId = Uuid.random().toString())
        assertNull(validateScheduledTask(withId))
    }

    @Test
    fun `date key round trips through storage format`() {
        val date = LocalDate.parse("2026-12-25")
        assertEquals(date, parseScheduledDate(formatScheduledDate(date)))
        assertNull(parseScheduledDate("not-a-date"))
        assertNull(parseScheduledDate("  "))
    }
}
