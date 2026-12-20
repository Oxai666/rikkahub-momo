package me.rerere.rikkahub.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.SCHEDULED_TASK_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkahub.data.log.AppLog
import me.rerere.rikkahub.scheduled.ScheduledTaskRepository
import me.rerere.rikkahub.scheduled.ScheduledTaskRunner
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

private const val TAG = "ScheduledTaskFgs"

/**
 * 定时任务执行期间把进程留在前台。
 *
 * 之前 [me.rerere.rikkahub.scheduled.ScheduledTaskReceiver] 在 `goAsync()` 里直接等完整一轮
 * LLM 生成，广播窗口只有几十秒，长回复会被系统中途杀掉。现在广播只负责启动本服务，
 * 实际执行与前台保活都在服务里做；服务在任务结束后自动 stopSelf。
 */
class ScheduledTaskForegroundService : Service(), KoinComponent {
    companion object {
        private const val ACTION_START = "me.rerere.rikkahub.action.SCHEDULED_TASK_START"
        private const val EXTRA_TASK_ID = "task_id"
        private const val EXTRA_DUE_AT = "due_at"

        const val NOTIFICATION_ID = 2006

        fun start(context: Context, taskId: String, dueAtMs: Long): Boolean {
            val intent = Intent(context, ScheduledTaskForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_DUE_AT, dueAtMs)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.onFailure {
                Log.e(TAG, "Unable to start scheduled task foreground service", it)
            }.getOrDefault(false)
        }
    }

    private val repository: ScheduledTaskRepository by inject()
    private val runner: ScheduledTaskRunner by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var isForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val taskId = intent.getStringExtra(EXTRA_TASK_ID)
        val dueAtMs = intent.getLongExtra(EXTRA_DUE_AT, 0L)
        if (taskId.isNullOrBlank() || dueAtMs <= 0L) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        scope.launch {
            try {
                val task = repository.consumeDue(taskId, dueAtMs)
                if (task != null) runner.execute(task, dueAtMs)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                AppLog.e(TAG, "scheduled task execution failed: $taskId", t)
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (isForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timed out (type=$fgsType)")
        scope.cancel()
        if (isForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        stopSelf()
    }

    private fun enterForeground(): Boolean = try {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        isForeground = true
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed to enter foreground", e)
        false
    }

    private fun buildNotification() =
        NotificationCompat.Builder(this, SCHEDULED_TASK_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rikkahub)
            .setContentTitle(getString(R.string.scheduled_task_running_title))
            .setContentText(getString(R.string.scheduled_task_running_text))
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    NOTIFICATION_ID,
                    Intent(this, RouteActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
}
