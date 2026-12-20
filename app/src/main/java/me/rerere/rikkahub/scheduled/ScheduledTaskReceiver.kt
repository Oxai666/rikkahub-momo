package me.rerere.rikkahub.scheduled

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.log.AppLog
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 定时任务的广播入口。
 *
 * 只做两件事：到点把这一轮交给 [ScheduledTaskRunner]，以及开机 / 改时间 / 授权变化时重排闹钟。
 * 不在这里等模型回复——[ScheduledTaskRunner] 自己跑完写运行记录。
 */
class ScheduledTaskReceiver : BroadcastReceiver(), KoinComponent {

    private val repository: ScheduledTaskRepository by inject()
    private val runner: ScheduledTaskRunner by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_FIRE) {
            val taskId = intent.data?.lastPathSegment
            val dueAtMs = intent.getLongExtra(EXTRA_DUE_AT, 0L)
            if (!taskId.isNullOrBlank() && dueAtMs > 0L) {
                val started = me.rerere.rikkahub.service.ScheduledTaskForegroundService.start(
                    context = context,
                    taskId = taskId,
                    dueAtMs = dueAtMs,
                )
                if (started) return
                Log.w(TAG, "startForegroundService failed, falling back to goAsync for task $taskId")
            }
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handle(intent)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                AppLog.e(TAG, "scheduled task broadcast failed: ${intent.action}", t)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(intent: Intent) {
        when (intent.action) {
            ACTION_FIRE -> {
                val taskId = intent.data?.lastPathSegment ?: return
                val dueAtMs = intent.getLongExtra(EXTRA_DUE_AT, 0L)
                if (dueAtMs <= 0L) return
                val task = repository.consumeDue(taskId, dueAtMs) ?: return
                runner.execute(task, dueAtMs)
            }

            ACTION_BOOT_COMPLETED,
            ACTION_MY_PACKAGE_REPLACED,
            ACTION_TIME_SET,
            ACTION_TIMEZONE_CHANGED,
            ACTION_EXACT_ALARM_PERMISSION_CHANGED -> {
                // 只重排后面的，不补跑错过的那几次
                repository.rescheduleAll()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "me.rikkahub.momo.scheduled.FIRE"
        const val EXTRA_DUE_AT = "dueAt"

        private const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
        private const val ACTION_MY_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
        private const val ACTION_TIME_SET = "android.intent.action.TIME_SET"
        private const val ACTION_TIMEZONE_CHANGED = "android.intent.action.TIMEZONE_CHANGED"
        private const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        private const val TAG = "ScheduledTaskReceiver"
    }
}
