package me.rerere.rikkahub.scheduled.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduledTaskDao {

    @Query("SELECT * FROM scheduled_tasks ORDER BY hour, minute, name")
    fun observeAll(): Flow<List<ScheduledTaskEntity>>

    @Query("SELECT * FROM scheduled_tasks ORDER BY hour, minute, name")
    suspend fun getAll(): List<ScheduledTaskEntity>

    @Query("SELECT * FROM scheduled_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ScheduledTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: ScheduledTaskEntity)

    @Query("DELETE FROM scheduled_tasks WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ScheduledTaskRunDao {

    @Query(
        "SELECT * FROM scheduled_task_runs WHERE task_id = :taskId " +
            "ORDER BY started_at_ms DESC LIMIT :limit"
    )
    fun observeForTask(taskId: String, limit: Int): Flow<List<ScheduledTaskRunEntity>>

    @Query("SELECT * FROM scheduled_task_runs WHERE task_id = :taskId ORDER BY started_at_ms DESC LIMIT 1")
    suspend fun latestForTask(taskId: String): ScheduledTaskRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(run: ScheduledTaskRunEntity)

    /** 只留最近 [keep] 条，防止运行记录把表撑大。 */
    @Query(
        "DELETE FROM scheduled_task_runs WHERE task_id = :taskId AND id NOT IN (" +
            "SELECT id FROM scheduled_task_runs WHERE task_id = :taskId " +
            "ORDER BY started_at_ms DESC LIMIT :keep)"
    )
    suspend fun trim(taskId: String, keep: Int)

    @Query("DELETE FROM scheduled_task_runs WHERE task_id = :taskId")
    suspend fun deleteForTask(taskId: String)

    /** 进程被杀时还在 running 的行，启动时改成 interrupted。 */
    @Query(
        "UPDATE scheduled_task_runs SET status = 'interrupted', error = :reason, finished_at_ms = :nowMs " +
            "WHERE status = 'running'"
    )
    suspend fun interruptRunning(nowMs: Long, reason: String)
}
