package me.rerere.rikkahub.web

/**
 * /api/auth/token 的失败登录限速：同一来源在 [windowMillis] 内失败 [maxFailures] 次后，
 * 封禁 [blockMillis]；成功登录清零。
 */
internal class WebAuthRateLimiter(
    private val maxFailures: Int = 5,
    private val windowMillis: Long = 60_000L,
    private val blockMillis: Long = 300_000L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private data class Entry(
        var windowStart: Long,
        var failures: Int,
        var blockedUntil: Long,
    )

    private val entries = mutableMapOf<String, Entry>()

    /** 返回还需要等待的秒数；0 表示未封禁。 */
    @Synchronized
    fun blockedSeconds(key: String): Long {
        val now = clock()
        prune(now)
        val entry = entries[key] ?: return 0
        if (entry.blockedUntil > now) {
            return ((entry.blockedUntil - now + 999) / 1000).coerceAtLeast(1)
        }
        if (now - entry.windowStart > windowMillis) entries.remove(key)
        return 0
    }

    @Synchronized
    fun recordFailure(key: String) {
        val now = clock()
        prune(now)
        val entry = entries.getOrPut(key) { Entry(now, 0, 0) }
        if (entry.blockedUntil <= now) {
            if (entry.blockedUntil > 0 || now - entry.windowStart > windowMillis) {
                entry.blockedUntil = 0
                entry.windowStart = now
                entry.failures = 0
            }
        }
        entry.failures += 1
        if (entry.failures >= maxFailures) {
            entry.blockedUntil = now + blockMillis
            entry.failures = 0
            entry.windowStart = now
        }
    }

    @Synchronized
    fun recordSuccess(key: String) {
        entries.remove(key)
    }

    private fun prune(now: Long) {
        if (entries.size <= 1024) return
        entries.entries.removeIf { (_, entry) ->
            entry.blockedUntil <= now && now - entry.windowStart > windowMillis
        }
    }
}
