package me.rerere.rikkahub.scheduled

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import me.rerere.rikkahub.scheduled.ScheduledTaskReceiver.Companion.ACTION_FIRE

/**
 * 把任务挂到系统闹钟上（照 Kelivo 的 ScheduledTasks.arm）。
 *
 * 一条任务一个 PendingIntent：靠 data URI 里的任务 id 区分，不用 requestCode。
 * Android 12+ 没有「精确闹钟」权限时退回 `setAndAllowWhileIdle`（不准时但一定会跑），
 * 界面会提示去授权。
 */
class ScheduledTaskScheduler(context: Context) {

    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    /** 按任务的 [ScheduledTask.nextRunAtMs] 设闹钟；关着或没有下一次就先撤掉。 */
    fun arm(task: ScheduledTask) {
        cancel(task.id)
        val next = task.nextRunAtMs ?: return
        if (!task.enabled) return
        runCatching {
            val pending = pendingIntent(task.id, next)
            if (canScheduleExact()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
            }
        }
    }

    fun cancel(taskId: String) {
        runCatching { alarmManager.cancel(pendingIntent(taskId, 0L)) }
    }

    private fun pendingIntent(taskId: String, dueAtMs: Long): PendingIntent {
        val intent = Intent(appContext, ScheduledTaskReceiver::class.java)
            .setAction(ACTION_FIRE)
            .setData(
                Uri.Builder()
                    .scheme("rikkahub-schedule")
                    .authority("task")
                    .appendPath(taskId)
                    .build()
            )
            .putExtra(ScheduledTaskReceiver.EXTRA_DUE_AT, dueAtMs)
        return PendingIntent.getBroadcast(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
