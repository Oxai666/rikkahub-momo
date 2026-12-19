package me.rerere.rikkahub.data.db.migrations

import androidx.room.DeleteTable
import androidx.room.migration.AutoMigrationSpec

/**
 * 37 → 38：自动化工作流删了，两张表一起 drop；
 * 新增的两张定时任务表（scheduled_tasks / scheduled_task_runs）由 Room 自动建。
 */
@DeleteTable.Entries(
    DeleteTable(tableName = "workflows"),
    DeleteTable(tableName = "workflow_runs"),
)
class Migration_37_38 : AutoMigrationSpec
