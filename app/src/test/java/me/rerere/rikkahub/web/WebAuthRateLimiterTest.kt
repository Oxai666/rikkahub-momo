package me.rerere.rikkahub.web

import org.junit.Assert.assertEquals
import org.junit.Test

class WebAuthRateLimiterTest {
    private var now = 1_000_000L
    private val limiter = WebAuthRateLimiter(
        maxFailures = 3,
        windowMillis = 60_000L,
        blockMillis = 300_000L,
        clock = { now },
    )

    @Test
    fun `blocks after max failures and unblocks after block window`() {
        assertEquals(0L, limiter.blockedSeconds("1.2.3.4"))
        repeat(3) { limiter.recordFailure("1.2.3.4") }
        assertEquals(300L, limiter.blockedSeconds("1.2.3.4"))
        now += 300_000L
        assertEquals(0L, limiter.blockedSeconds("1.2.3.4"))
    }

    @Test
    fun `success resets failures and other hosts are unaffected`() {
        repeat(2) { limiter.recordFailure("1.2.3.4") }
        limiter.recordSuccess("1.2.3.4")
        repeat(2) { limiter.recordFailure("1.2.3.4") }
        assertEquals(0L, limiter.blockedSeconds("1.2.3.4"))
        assertEquals(0L, limiter.blockedSeconds("5.6.7.8"))
    }

    @Test
    fun `old failures outside window are discarded`() {
        repeat(2) { limiter.recordFailure("1.2.3.4") }
        now += 61_000L
        limiter.recordFailure("1.2.3.4")
        assertEquals(0L, limiter.blockedSeconds("1.2.3.4"))
    }

    @Test
    fun `retry after seconds rounded up`() {
        repeat(3) { limiter.recordFailure("1.2.3.4") }
        now += 299_500L
        assertEquals(1L, limiter.blockedSeconds("1.2.3.4"))
    }
}
