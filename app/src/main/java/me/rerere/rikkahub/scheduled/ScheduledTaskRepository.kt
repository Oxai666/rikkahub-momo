package me.rerere.rikkahub.scheduled

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.rerere.rikkahub.scheduled.db.ScheduledTaskDao
import me.rerere.rikkahub.scheduled.db.ScheduledTaskRunDao
import me.rerere.rikkahub.scheduled.db.toEntity
import me.rerere.rikkahub.scheduled.db.toRun
import me.rerere.rikkahub.scheduled.db.toTask

/**
 * 定时任务的读写 + 闹钟编排。
 *
 * 落盘（Room）是唯一事实来源，闹钟只是「到点叫醒」：每次保存 / 开关 / 启动 / 重启 /
 * 改系统时间都把下一次触发重算一遍再挂到 AlarmManager 上；错过的那几次不补跑
 * （跟 Kelivo 一样，宁可漏一次也不要在开机时连发一串消息）。
 */
class ScheduledTaskRepository(
    private val dao: ScheduledTaskDao,
    private val runDao: ScheduledTaskRunDao,
    private val scheduler: ScheduledTaskScheduler,
) {

    fun observeTasks(): Flow<List<ScheduledTask>> =
        dao.observeAll().map { rows -> rows.map { it.toTask() } }

    fun observeRuns(taskId: String): Flow<List<ScheduledTaskRun>> =
        runDao.observeForTask(taskId, ScheduledTaskLimits.KEEP_RUNS_PER_TASK)
            .map { rows -> rows.map { it.toRun() } }

    suspend fun getTask(id: String): ScheduledTask? = dao.getById(id)?.toTask()

    /** 保存并重算下一次；返回落盘后的那一份（带 nextRunAtMs / exhausted）。 */
    suspend fun save(task: ScheduledTask, nowMs: Long = System.currentTimeMillis()): ScheduledTask {
        val next = if (task.enabled) ScheduledTaskTime.next(task, nowMs) else null
        val stored = task.copy(
            nextRunAtMs = next,
            exhausted = task.enabled && next == null,
            updatedAtMs = nowMs,
        )
        dao.upsert(stored.toEntity())
        scheduler.arm(stored)
        return stored
    }

    suspend fun setEnabled(id: String, enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val task = getTask(id) ?: return
        save(task.copy(enabled = enabled), nowMs)
    }

    suspend fun delete(id: String) {
        scheduler.cancel(id)
        dao.delete(id)
        runDao.deleteForTask(id)
    }

    /**
     * 重排所有任务的闹钟。App 启动、开机、改时间、时区变了都调它。
     * 只排将来的：已经错过的触发直接跳过，用 [nowMs] 当下一次计算的起点。
     */
    suspend fun rescheduleAll(nowMs: Long = System.currentTimeMillis()) {
        dao.getAll().forEach { entity ->
            val task = entity.toTask()
            val next = if (task.enabled) ScheduledTaskTime.next(task, nowMs) else null
            val stored = task.copy(nextRunAtMs = next, exhausted = task.enabled && next == null)
            if (stored != task) dao.upsert(stored.toEntity())
            scheduler.arm(stored)
        }
    }

    /**
     * 闹钟响了。核对这条任务确实开着、并且等的就是这一次触发，先把下一次排好再把任务快照交出去。
     * 过期 / 对不上的闹钟返回 null，什么都不做。
     */
    suspend fun consumeDue(
        taskId: String,
        dueAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): ScheduledTask? {
        val task = getTask(taskId) ?: return null
        if (!task.enabled || task.nextRunAtMs != dueAtMs) return null
        val next = ScheduledTaskTime.next(task, maxOf(nowMs, dueAtMs))
        val stored = task.copy(nextRunAtMs = next, exhausted = next == null, updatedAtMs = nowMs)
        dao.upsert(stored.toEntity())
        if (next != null) scheduler.arm(stored) else scheduler.cancel(taskId)
        return stored
    }

    suspend fun insertRun(run: ScheduledTaskRun) {
        runDao.upsert(run.toEntity())
        runDao.trim(run.taskId, ScheduledTaskLimits.KEEP_RUNS_PER_TASK)
    }

    suspend fun finishRun(run: ScheduledTaskRun) {
        runDao.upsert(run.toEntity())
    }

    suspend fun latestRun(taskId: String): ScheduledTaskRun? = runDao.latestForTask(taskId)?.toRun()

    /** 进程被杀时留在 running 的运行记录，启动时统一收成 interrupted。 */
    suspend fun interruptStaleRuns(nowMs: Long = System.currentTimeMillis()) {
        runDao.interruptRunning(nowMs, "process_terminated")
    }
}
