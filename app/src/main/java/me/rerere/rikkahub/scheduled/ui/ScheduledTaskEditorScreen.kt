package me.rerere.rikkahub.scheduled.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.scheduled.ScheduledTask
import me.rerere.rikkahub.scheduled.ScheduledTaskError
import me.rerere.rikkahub.scheduled.ScheduledTaskMode
import me.rerere.rikkahub.scheduled.ScheduledTaskRepeat
import me.rerere.rikkahub.scheduled.parseScheduledDate
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import kotlin.uuid.Uuid

private val WEEKDAY_LABELS = listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")

/** 定时任务的新建 / 编辑页。 */
@Composable
fun ScheduledTaskEditorScreen(taskId: String, vm: ScheduledTasksViewModel = koinViewModel()) {
    val navController = LocalNavController.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assistants by vm.assistants.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var id by remember { mutableStateOf(taskId.ifBlank { Uuid.random().toString() }) }
    var createdAtMs by remember { mutableStateOf(0L) }
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var assistantId by remember { mutableStateOf<Uuid?>(null) }
    var mode by remember { mutableStateOf(ScheduledTaskMode.NEW_CHAT) }
    var conversationId by remember { mutableStateOf<String?>(null) }
    var conversationTitle by remember { mutableStateOf("") }
    var hour by remember { mutableStateOf(8) }
    var minute by remember { mutableStateOf(0) }
    var weekdays by remember { mutableStateOf(ScheduledTask.ALL_DAYS) }
    var onceDate by remember { mutableStateOf<String?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var showAssistantPicker by remember { mutableStateOf(false) }
    var showConversationPicker by remember { mutableStateOf(false) }
    var conversations by remember { mutableStateOf<List<Conversation>>(emptyList()) }

    LaunchedEffect(taskId) {
        if (taskId.isNotBlank()) {
            vm.getTask(taskId)?.let { task ->
                id = task.id
                createdAtMs = task.createdAtMs
                name = task.name
                prompt = task.prompt
                assistantId = task.assistantId
                mode = task.mode
                conversationId = task.conversationId
                hour = task.hour
                minute = task.minute
                weekdays = task.weekdays.ifEmpty { ScheduledTask.ALL_DAYS }
                onceDate = task.onceDate
                enabled = task.enabled
            }
        }
    }

    // 新建时默认选第一个助手，省得再点一次
    LaunchedEffect(assistants) {
        if (assistantId == null && assistants.isNotEmpty()) assistantId = assistants.first().id
    }

    // 编辑「接续会话」时把会话标题补出来
    LaunchedEffect(conversationId) {
        if (conversationTitle.isBlank()) {
            val existing = conversationId?.takeIf { it.isNotBlank() }
            if (existing != null) {
                conversations = vm.recentConversations()
                conversationTitle = conversations.firstOrNull { it.id.toString() == existing }?.title.orEmpty()
            }
        }
    }

    fun repeatOf(): ScheduledTaskRepeat = when {
        !onceDate.isNullOrBlank() -> ScheduledTaskRepeat.ONCE
        weekdays == ScheduledTask.ALL_DAYS -> ScheduledTaskRepeat.DAILY
        weekdays == ScheduledTask.WEEKDAYS_ONLY -> ScheduledTaskRepeat.WEEKDAYS
        else -> ScheduledTaskRepeat.CUSTOM
    }

    fun save() {
        val target = assistantId
        if (target == null) {
            Toast.makeText(context, "先选一个助手", Toast.LENGTH_SHORT).show()
            return
        }
        val task = ScheduledTask(
            id = id,
            name = name.trim(),
            prompt = prompt,
            assistantId = target,
            hour = hour,
            minute = minute,
            weekdays = weekdays.ifEmpty { ScheduledTask.ALL_DAYS },
            enabled = enabled,
            mode = mode,
            conversationId = if (mode == ScheduledTaskMode.FOLLOW_UP) conversationId else null,
            onceDate = onceDate,
            createdAtMs = if (createdAtMs == 0L) System.currentTimeMillis() else createdAtMs,
            updatedAtMs = System.currentTimeMillis(),
        )
        scope.launch {
            val error = vm.save(task)
            if (error != null) {
                Toast.makeText(context, scheduledTaskErrorMessage(error), Toast.LENGTH_LONG).show()
            } else {
                navController.popBackStack()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (taskId.isBlank()) R.string.scheduled_task_editor_title_new
                            else R.string.scheduled_task_editor_title_edit
                        )
                    )
                },
                navigationIcon = { BackButton() },
                actions = {
                    TextButton(onClick = { save() }) {
                        Text(stringResource(R.string.scheduled_task_save))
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
                .padding(16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.scheduled_task_name)) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text(stringResource(R.string.scheduled_task_prompt)) },
                minLines = 3,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // 助手
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.scheduled_task_assistant),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAssistantPicker = true }) {
                    val selected = assistants.firstOrNull { it.id == assistantId }
                    Text(selected?.name?.ifBlank { stringResource(R.string.scheduled_tasks_unnamed) } ?: "未选择")
                }
            }

            // 发到哪：新对话 / 接续会话
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.scheduled_task_mode),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = mode == ScheduledTaskMode.NEW_CHAT,
                        onClick = { mode = ScheduledTaskMode.NEW_CHAT },
                        label = { Text(stringResource(R.string.scheduled_task_mode_new_chat)) },
                    )
                    FilterChip(
                        selected = mode == ScheduledTaskMode.FOLLOW_UP,
                        onClick = { mode = ScheduledTaskMode.FOLLOW_UP },
                        label = { Text(stringResource(R.string.scheduled_task_mode_follow_up)) },
                    )
                }
                if (mode == ScheduledTaskMode.FOLLOW_UP) {
                    TextButton(onClick = {
                        showConversationPicker = true
                        scope.launch { conversations = vm.recentConversations() }
                    }) {
                        Text(
                            conversationTitle.ifBlank {
                                if (conversationId.isNullOrBlank()) {
                                    stringResource(R.string.scheduled_task_pick_conversation)
                                } else {
                                    conversationId.orEmpty()
                                }
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 重复方式
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.scheduled_task_repeat),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    val current = repeatOf()
                    FilterChip(
                        selected = current == ScheduledTaskRepeat.DAILY,
                        onClick = {
                            onceDate = null
                            weekdays = ScheduledTask.ALL_DAYS
                        },
                        label = { Text(stringResource(R.string.scheduled_task_repeat_daily)) },
                    )
                    FilterChip(
                        selected = current == ScheduledTaskRepeat.WEEKDAYS,
                        onClick = {
                            onceDate = null
                            weekdays = ScheduledTask.WEEKDAYS_ONLY
                        },
                        label = { Text(stringResource(R.string.scheduled_task_repeat_weekdays)) },
                    )
                    FilterChip(
                        selected = current == ScheduledTaskRepeat.CUSTOM,
                        onClick = {
                            onceDate = null
                            if (weekdays == ScheduledTask.ALL_DAYS) weekdays = setOf(1)
                        },
                        label = { Text(stringResource(R.string.scheduled_task_repeat_custom)) },
                    )
                    FilterChip(
                        selected = current == ScheduledTaskRepeat.ONCE,
                        onClick = {
                            onceDate = LocalDate.now().toString()
                            weekdays = ScheduledTask.ALL_DAYS
                        },
                        label = { Text(stringResource(R.string.scheduled_task_repeat_once)) },
                    )
                }
                if (repeatOf() == ScheduledTaskRepeat.CUSTOM) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        WEEKDAY_LABELS.forEach { (day, label) ->
                            FilterChip(
                                selected = day in weekdays,
                                onClick = {
                                    weekdays = if (day in weekdays) weekdays - day else weekdays + day
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                if (repeatOf() == ScheduledTaskRepeat.ONCE) {
                    TextButton(onClick = {
                        val date = parseScheduledDate(onceDate) ?: LocalDate.now()
                        DatePickerDialog(
                            context,
                            { _, year, month, dayOfMonth ->
                                onceDate = "%04d-%02d-%02d".format(year, month + 1, dayOfMonth)
                            },
                            date.year,
                            date.monthValue - 1,
                            date.dayOfMonth,
                        ).show()
                    }) {
                        Text(onceDate ?: stringResource(R.string.scheduled_task_pick_date))
                    }
                }
            }

            // 时间 + 启用：同一张卡里的两行
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.scheduled_task_time),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        TimePickerDialog(context, { _, h, m ->
                            hour = h
                            minute = m
                        }, hour, minute, true).show()
                    }) {
                        Text(
                            text = "%02d:%02d".format(hour, minute),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.scheduled_task_enabled),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }

            if (taskId.isNotBlank()) {
                TextButton(onClick = {
                    vm.delete(id)
                    navController.popBackStack()
                }) {
                    Text(
                        text = stringResource(R.string.scheduled_tasks_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showAssistantPicker) {
        AlertDialog(
            onDismissRequest = { showAssistantPicker = false },
            title = { Text(stringResource(R.string.scheduled_task_pick_assistant)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    assistants.forEach { assistant ->
                        TextButton(onClick = {
                            assistantId = assistant.id
                            showAssistantPicker = false
                        }) {
                            Text(assistant.name.ifBlank { stringResource(R.string.scheduled_tasks_unnamed) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAssistantPicker = false }) {
                    Text(stringResource(R.string.scheduled_tasks_cancel))
                }
            },
        )
    }

    if (showConversationPicker) {
        AlertDialog(
            onDismissRequest = { showConversationPicker = false },
            title = { Text(stringResource(R.string.scheduled_task_pick_conversation)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    conversations.forEach { conversation ->
                        TextButton(onClick = {
                            conversationId = conversation.id.toString()
                            conversationTitle = conversation.title
                            showConversationPicker = false
                        }) {
                            Text(
                                conversation.title.ifBlank { stringResource(R.string.scheduled_tasks_unnamed) },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConversationPicker = false }) {
                    Text(stringResource(R.string.scheduled_tasks_cancel))
                }
            },
        )
    }
}

private fun scheduledTaskErrorMessage(error: ScheduledTaskError): String = when (error) {
    ScheduledTaskError.NAME_BLANK -> "名字不能为空"
    ScheduledTaskError.NAME_TOO_LONG -> "名字太长"
    ScheduledTaskError.PROMPT_BLANK -> "要发送的内容不能为空"
    ScheduledTaskError.PROMPT_TOO_LONG -> "内容太长"
    ScheduledTaskError.INVALID_TIME -> "时间不对"
    ScheduledTaskError.NO_WEEKDAYS -> "至少选一个星期"
    ScheduledTaskError.INVALID_WEEKDAY -> "星期取值不对"
    ScheduledTaskError.MISSING_CONVERSATION -> "接续会话要先选一个会话"
    ScheduledTaskError.INVALID_CONVERSATION -> "选中的会话 id 不对"
    ScheduledTaskError.INVALID_DATE -> "日期格式不对"
    ScheduledTaskError.INVALID_DATE_RANGE -> "日期范围不对"
    ScheduledTaskError.SCHEDULE_ENDED -> "这个计划已经不会有下一次了，改一下日期或关掉它"
}
