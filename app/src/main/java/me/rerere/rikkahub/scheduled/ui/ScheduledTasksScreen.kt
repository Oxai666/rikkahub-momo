package me.rerere.rikkahub.scheduled.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.scheduled.ScheduledTask
import me.rerere.rikkahub.scheduled.ScheduledTaskMode
import me.rerere.rikkahub.scheduled.ScheduledTaskRun
import me.rerere.rikkahub.scheduled.ScheduledTaskRunStatus
import me.rerere.rikkahub.scheduled.ScheduledTaskTime
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.StatusPill
import me.rerere.rikkahub.ui.components.ui.tint
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 设置 → 定时任务：渐变任务卡 + 开关 + 立即运行 + 最近一次结果。 */
@Composable
fun ScheduledTasksScreen(vm: ScheduledTasksViewModel = koinViewModel()) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val assistants by vm.assistants.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var exactAllowed by remember { mutableStateOf(vm.canScheduleExact()) }
    var pendingDelete by remember { mutableStateOf<ScheduledTask?>(null) }

    // 从系统的「精确闹钟」授权页回来时刷新一下提示
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) exactAllowed = vm.canScheduleExact()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scheduled_tasks_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = { navController.navigate(Screen.ScheduledTaskEditor("")) }) {
                        Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.scheduled_tasks_add))
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!exactAllowed) {
                ExactAlarmHint(
                    onGrant = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${context.packageName}"),
                                )
                            )
                        }
                    }
                )
            }

            if (tasks.isEmpty()) {
                EmptyTasksHint()
            }

            tasks.forEach { task ->
                key(task.id) {
                    val assistantName = assistants.firstOrNull { it.id == task.assistantId }
                        ?.name
                        ?.ifBlank { null }
                        ?: "助手已删除"
                    ScheduledTaskCard(
                        task = task,
                        assistantName = assistantName,
                        vm = vm,
                        onEdit = { navController.navigate(Screen.ScheduledTaskEditor(task.id)) },
                        onDelete = { pendingDelete = task },
                    )
                }
            }
        }
    }

    pendingDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.scheduled_tasks_delete_title)) },
            text = { Text(stringResource(R.string.scheduled_tasks_delete_message, task.name)) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(task.id)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.scheduled_tasks_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.scheduled_tasks_cancel))
                }
            },
        )
    }
}

@Composable
private fun ExactAlarmHint(onGrant: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.scheduled_tasks_exact_alarm_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Button(onClick = onGrant, shape = RoundedCornerShape(16.dp)) {
            Text(stringResource(R.string.scheduled_tasks_exact_alarm_grant))
        }
    }
}

@Composable
private fun EmptyTasksHint() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = stringResource(R.string.scheduled_tasks_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScheduledTaskCard(
    task: ScheduledTask,
    assistantName: String,
    vm: ScheduledTasksViewModel,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val runsFlow = remember(task.id) { vm.observeRuns(task.id) }
    val runs by runsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val tone = when {
        !task.enabled -> AccessTone.OFF
        task.exhausted -> AccessTone.WARN
        else -> AccessTone.OK
    }
    val tint = tone.tint()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = 0.22f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                )
            )
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 40.dp, y = (-44).dp)
                .size(132.dp)
                .background(tint.copy(alpha = 0.10f), CircleShape)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(tint.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = tint,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = task.name.ifBlank { stringResource(R.string.scheduled_tasks_unnamed) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = scheduledTaskSummary(task),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = task.enabled,
                    onCheckedChange = { vm.setEnabled(task.id, it) },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoChip("下次", nextRunShort(task), Modifier.weight(1f))
                InfoChip("助手", assistantName, Modifier.weight(1f))
                InfoChip(
                    "发到",
                    if (task.mode == ScheduledTaskMode.NEW_CHAT) "新对话" else "接续会话",
                    Modifier.weight(1f),
                )
            }

            runs.firstOrNull()?.let { run -> RunStatusLine(run) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.runNow(task) },
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(stringResource(R.string.scheduled_tasks_run_now))
                }
                TextButton(onClick = onEdit) {
                    Text(stringResource(R.string.scheduled_tasks_edit))
                }
                TextButton(onClick = onDelete) {
                    Text(
                        text = stringResource(R.string.scheduled_tasks_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun RunStatusLine(run: ScheduledTaskRun) {
    val tone = when (run.status) {
        ScheduledTaskRunStatus.RUNNING -> AccessTone.BUSY
        ScheduledTaskRunStatus.COMPLETED -> AccessTone.OK
        ScheduledTaskRunStatus.FAILED -> AccessTone.ERROR
        ScheduledTaskRunStatus.INTERRUPTED -> AccessTone.WARN
    }
    val label = when (run.status) {
        ScheduledTaskRunStatus.RUNNING -> "运行中"
        ScheduledTaskRunStatus.COMPLETED -> "已完成"
        ScheduledTaskRunStatus.FAILED -> "失败"
        ScheduledTaskRunStatus.INTERRUPTED -> "已中断"
    }
    val detail = run.error?.takeIf { it.isNotBlank() }
        ?: run.preview?.replace('\n', ' ')?.takeIf { it.isNotBlank() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusPill(text = "$label · ${formatRunTime(run.startedAtMs)}", tone = tone)
        Text(
            text = detail.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 「每天 08:00」「工作日 09:30」「周一、周三 20:00」「一次 2026-12-25 08:00」 */
internal fun scheduledTaskSummary(task: ScheduledTask): String {
    val time = "%02d:%02d".format(task.hour, task.minute)
    val once = task.onceDate
    if (!once.isNullOrBlank()) return "一次 ｜ $once $time"
    val weekdays = task.weekdays.sorted()
    val dayPart = when {
        weekdays.size == 7 -> "每天"
        weekdays == (1..5).toList() -> "工作日"
        else -> weekdays.joinToString("、") { weekdayName(it) }
    }
    return "$dayPart ｜ $time"
}

private fun weekdayName(day: Int): String = when (day) {
    1 -> "周一"
    2 -> "周二"
    3 -> "周三"
    4 -> "周四"
    5 -> "周五"
    6 -> "周六"
    else -> "周日"
}

private fun nextRunShort(task: ScheduledTask): String {
    if (task.exhausted) return "已结束"
    val next = task.nextRunAtMs
    if (next != null) return ScheduledTaskTime.formatTrigger(next)
    return if (!task.enabled) "已关闭" else "没有下一次"
}

private val runTimeFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatRunTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(runTimeFormat)
