package me.rerere.rikkahub.ui.pages.chat

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowDpSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.LeftToRightListBullet
import me.rerere.hugeicons.stroke.Menu03
import me.rerere.hugeicons.stroke.MessageAdd01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.Share04
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ChatScrollMode
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.datastore.getSelectedASRProvider
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.BackgroundShellStatus
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.service.SessionActivity
import me.rerere.rikkahub.ui.components.ai.BackgroundTasksSheet
import me.rerere.rikkahub.ui.components.ai.ChatAttachmentPickerActions
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.components.ai.ContextMeterButton
import me.rerere.rikkahub.ui.components.ai.FilesPicker
import me.rerere.rikkahub.ui.components.ai.GoalSheet
import me.rerere.rikkahub.ui.components.ai.SearchMode
import me.rerere.rikkahub.ui.components.ai.buildContextUsage
import me.rerere.rikkahub.ui.components.ai.completion.WorkspaceCompletionProvider
import me.rerere.rikkahub.ui.components.ai.rememberChatAttachmentPickerActions
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.EditStateContent
import me.rerere.rikkahub.ui.hooks.useEditState
import me.rerere.rikkahub.ui.pages.home.isHomeTwoPane
import me.rerere.rikkahub.utils.base64Decode
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import kotlin.uuid.Uuid

@Composable
fun ChatPage(id: Uuid, text: String?, files: List<Uri>, nodeId: Uuid? = null, assistantId: Uuid? = null) {
    val vm: ChatVM = koinViewModel(
        parameters = {
            parametersOf(id.toString(), assistantId?.toString())
        }
    )
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()

    val setting by vm.settings.collectAsStateWithLifecycle()
    val conversation by vm.conversation.collectAsStateWithLifecycle()
    val loadingJob by vm.conversationJob.collectAsStateWithLifecycle()
    val processingStatus by vm.processingStatus.collectAsStateWithLifecycle()
    val currentChatModel by vm.currentChatModel.collectAsStateWithLifecycle()
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    val canContinue by vm.canContinue.collectAsStateWithLifecycle()
    val autoApprove by vm.autoApprove.collectAsStateWithLifecycle()

    // 新会话发出第一条消息前，跟随抽屉当前选中的文件夹（#2133）
    val drawerVm: ChatDrawerVM = koinViewModel(viewModelStoreOwner = LocalContext.current as ComponentActivity)
    val selectedFolderId by drawerVm.selectedFolderId.collectAsStateWithLifecycle()
    // IM 模式没有抽屉，新会话不归入任何文件夹
    val imMode = navController.isImMode
    LaunchedEffect(selectedFolderId, imMode) {
        vm.updateDraftFolder(if (imMode) null else selectedFolderId)
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val softwareKeyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    // Handle back press when drawer is open
    // IM 模式不显示抽屉：从打开的抽屉进设置再开启 IM 模式时，恢复出的抽屉状态仍是打开的，不能拦截返回
    BackHandler(enabled = !imMode && drawerState.isOpen) {
        scope.launch {
            drawerState.close()
        }
    }

    // Clear input focus so popup transitions cannot reopen the keyboard.
    LaunchedEffect(drawerState.isOpen) {
        if (drawerState.isOpen) {
            focusManager.clearFocus(force = true)
            softwareKeyboardController?.hide()
        }
    }

    val windowAdaptiveInfo = currentWindowDpSize()
    val isBigScreen =
        windowAdaptiveInfo.width > windowAdaptiveInfo.height && windowAdaptiveInfo.width >= 1100.dp

    // 进入大屏（永久抽屉）模式时重置抽屉状态为关闭，
    // 避免从横屏旋转回竖屏后，模态抽屉残留为打开状态且无法关闭（#1304）
    LaunchedEffect(isBigScreen) {
        if (isBigScreen && drawerState.isOpen) {
            drawerState.close()
        }
    }

    val startVoiceMode = rememberVoiceModeStarter(vm, setting)

    val inputState = vm.inputState

    // 处理传入的 files 和 text 参数，和草稿的先后由 VM 决定
    LaunchedEffect(files, text) {
        vm.applyIncomingContent(files, text?.base64Decode())
    }

    val chatListState = rememberLazyListState()
    LaunchedEffect(nodeId, conversation.messageNodes.size) {
        if (!vm.chatListInitialized && conversation.messageNodes.isNotEmpty()) {
            if (nodeId != null) {
                val index = conversation.messageNodes.indexOfFirst { it.id == nodeId }
                if (index >= 0) {
                    chatListState.scrollToItem(index)
                }
            } else {
                chatListState.requestScrollToItem(conversation.currentMessages.size + 5)
            }
            vm.chatListInitialized = true
        }
    }

    when {
        // IM 模式下聊天页是从 Home 推进来的二级页面，不带抽屉；宽屏时它在首页右侧，不需要返回按钮
        imMode -> {
            ChatPageContent(
                onStartVoiceMode = startVoiceMode,
                inputState = inputState,
                loadingJob = loadingJob,
                processingStatus = processingStatus,
                setting = setting,
                conversation = conversation,
                drawerState = drawerState,
                navController = navController,
                vm = vm,
                chatListState = chatListState,
                assistant = assistant,
                currentChatModel = currentChatModel,
                bigScreen = isHomeTwoPane(),
                imMode = true,
                errors = errors,
                onDismissError = { vm.dismissError(it) },
                onClearAllErrors = { vm.clearAllErrors() },
                canContinue = canContinue,
                onContinueClick = { vm.continueGeneration() },
            )
        }

        isBigScreen -> {
            PermanentNavigationDrawer(
                drawerContent = {
                    ChatDrawerContent(
                        navController = navController,
                        current = conversation,
                        vm = vm,
                        settings = setting
                    )
                }
            ) {
                ChatPageContent(
                    onStartVoiceMode = startVoiceMode,
                    inputState = inputState,
                    loadingJob = loadingJob,
                    processingStatus = processingStatus,
                    setting = setting,
                    conversation = conversation,
                    drawerState = drawerState,
                    navController = navController,
                    vm = vm,
                    chatListState = chatListState,
                    assistant = assistant,
                    currentChatModel = currentChatModel,
                    bigScreen = true,
                    errors = errors,
                    onDismissError = { vm.dismissError(it) },
                    onClearAllErrors = { vm.clearAllErrors() },
                    canContinue = canContinue,
                    onContinueClick = { vm.continueGeneration() },
                )
            }
        }

        else -> {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ChatDrawerContent(
                        navController = navController,
                        current = conversation,
                        vm = vm,
                        settings = setting
                    )
                }
            ) {
                ChatPageContent(
                    onStartVoiceMode = startVoiceMode,
                    inputState = inputState,
                    loadingJob = loadingJob,
                    processingStatus = processingStatus,
                    setting = setting,
                    conversation = conversation,
                    drawerState = drawerState,
                    navController = navController,
                    vm = vm,
                    chatListState = chatListState,
                    assistant = assistant,
                    currentChatModel = currentChatModel,
                    bigScreen = false,
                    errors = errors,
                    onDismissError = { vm.dismissError(it) },
                    onClearAllErrors = { vm.clearAllErrors() },
                    canContinue = canContinue,
                    onContinueClick = { vm.continueGeneration() },
                )
            }
            BackHandler(drawerState.isOpen) {
                scope.launch { drawerState.close() }
            }
        }
    }
}

@Composable
private fun ChatPageContent(
    onStartVoiceMode: () -> Unit,
    inputState: ChatInputState,
    loadingJob: Job?,
    processingStatus: String? = null,
    setting: Settings,
    bigScreen: Boolean,
    imMode: Boolean = false,
    conversation: Conversation,
    drawerState: DrawerState,
    navController: Navigator,
    vm: ChatVM,
    chatListState: LazyListState,
    assistant: Assistant,
    currentChatModel: Model?,
    errors: List<ChatError>,
    onDismissError: (Uuid) -> Unit,
    onClearAllErrors: () -> Unit,
    /** 上一轮被打断时可续写，由调用方从 ChatVM 取 */
    canContinue: Boolean,
    onContinueClick: () -> Unit,
) {
    // 自动批准（YOLO）状态：输入框上的盾牌按钮按它上色
    val autoApprove by vm.autoApprove.collectAsStateWithLifecycle()
    // 开启要过确认框（脚枪），关闭直接生效
    var showYoloConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    // 目标面板：旗帜按钮点开，状态存在 GoalStore
    val goalKey = conversation.id.toString()
    var showGoalSheet by remember { mutableStateOf(false) }
    if (showGoalSheet) {
        val currentGoal by me.rerere.rikkahub.data.goal.GoalStore
            .observe(goalKey).collectAsStateWithLifecycle()
        val context = LocalContext.current
        GoalSheet(
            goalKey = goalKey,
            goal = currentGoal,
            onDismiss = { showGoalSheet = false },
            onResume = {
                showGoalSheet = false
                // 恢复目标后立刻发一句「继续推进目标。」，不然要等用户再打一条消息才动
                vm.handleMessageSend(
                    listOf(UIMessagePart.Text(context.getString(R.string.goal_resume_prompt)))
                )
            },
        )
    }
    // 自动批准开启前的确认：和设置页那个开关共用同一段文案
    if (showYoloConfirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showYoloConfirm = false },
            title = {
                Text(
                    text = stringResource(R.string.setting_page_tool_approvals_yolo_dialog_title),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                )
            },
            text = { Text(stringResource(R.string.setting_page_tool_approvals_yolo_dialog_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        showYoloConfirm = false
                        vm.setAutoApprove(true)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.setting_page_tool_approvals_yolo_dialog_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showYoloConfirm = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    val workspaceRepository: WorkspaceRepository = koinInject()
    val sessionActivity by vm.sessionActivity.collectAsStateWithLifecycle()

    var previewMode by rememberSaveable { mutableStateOf(false) }
    // 工具定义 / 工具提示词的真实估算：工具表（= 助手/模型/设置/会话级覆盖）变了就重算一次
    val toolEstimate by vm.toolEstimate.collectAsStateWithLifecycle()
    LaunchedEffect(
        conversation.id,
        assistant?.id,
        currentChatModel?.id,
        assistant?.localTools,
        assistant?.mcpServers,
        assistant?.enabledSkills,
        assistant?.pureMode,
        assistant?.collaborationMode,
        setting.enableWebFetchTools,
        conversation.toolScopeOverride,
        conversation.workspaceIdOverride,
    ) {
        vm.refreshToolEstimate()
    }
    // 只在最后一次请求的 usage 变化时重算，避免每个流式 token 都遍历全部消息
    val contextUsageAnchor = conversation.messageNodes.lastOrNull()?.currentMessage?.lastRequestUsage()
    val contextUsage = remember(
        conversation.id,
        contextUsageAnchor,
        currentChatModel?.id,
        assistant?.maxTokens,
        assistant?.systemPrompt,
        assistant?.localTools,
        assistant?.mcpServers,
        assistant?.enabledSkills,
        assistant?.modeInjectionIds,
        assistant?.lorebookIds,
        assistant?.presetMessages,
        setting.modeInjections,
        setting.lorebooks,
        setting.autoCompressThreshold,
        conversation.customSystemPrompt,
        conversation.currentMessages.size,
        toolEstimate,
    ) {
        buildContextUsage(
            conversation = conversation,
            model = currentChatModel,
            assistant = assistant,
            settings = setting,
            autoCompressThreshold = setting.autoCompressThreshold,
            toolEstimate = toolEstimate,
        )
    }
    val selectionState = rememberChatSelectionState()
    val hazeState = rememberHazeState()
    var showFilesSheet by remember { mutableStateOf(false) }
    val attachmentPickerActions = rememberChatAttachmentPickerActions(
        inputState = inputState,
        setting = setting,
        onAttachmentAdded = { showFilesSheet = false },
    )
    val allowAudioVideoAttachments =
        currentChatModel?.findProvider(setting.providers) is ProviderSetting.Google

    val completionProviders = remember(assistant.workspaceId, conversation.workspaceCwd, workspaceRepository) {
        assistant.workspaceId?.let { workspaceId ->
            listOf(
                WorkspaceCompletionProvider(
                    workspaceId = workspaceId.toString(),
                    repository = workspaceRepository,
                    currentCwd = conversation.workspaceCwd,
                )
            )
        }.orEmpty()
    }

    // 列表滚到标题栏下面时才显示胶囊背景，空页面或在顶部时按钮直接浮在背景上
    // 概览页有自己的列表，切过去后跟着它判断
    val previewListState = rememberLazyListState()
    val chatScrollAnchor = remember(setting.displaySetting.chatScrollMode) {
        ChatScrollAnchorState(followReply = setting.displaySetting.chatScrollMode == ChatScrollMode.FOLLOW_REPLY)
    }
    TTSAutoPlay(vm = vm, setting = setting, conversation = conversation)

    BackHandler(previewMode) {
        previewMode = false
    }

    val filesPickerContent: @Composable () -> Unit = {
        ChatFilesPickerContent(
            inputState = inputState,
            setting = setting,
            conversation = conversation,
            assistant = assistant,
            chatModel = currentChatModel,
            vm = vm,
            attachmentPickerActions = attachmentPickerActions,
            onStartVoiceMode = onStartVoiceMode,
            onDismiss = { showFilesSheet = false },
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        AssistantBackground(setting = setting, modifier = Modifier.hazeSource(hazeState))
        Scaffold(
            topBar = {
                TopBar(
                    conversation = conversation,
                    bigScreen = bigScreen,
                    drawerState = drawerState,
                    previewMode = previewMode,
                    contextUsage = contextUsage,
                    contextProvider = currentChatModel?.findProvider(setting.providers),
                    onBack = if (imMode && !bigScreen) navController::popBackStack else null,
                    onNewChat = {
                        navigateToChatPage(navController)
                    },
                    onToggleOverview = {
                        selectionState.selecting = false
                        previewMode = !previewMode
                    },
                    onUpdateTitle = {
                        vm.updateTitle(it)
                    }
                )
            },
            bottomBar = {
                val messageQueue by vm.messageQueue.collectAsStateWithLifecycle()
                val voiceState by vm.voiceSession.state.collectAsStateWithLifecycle()
                val backgroundTasks by vm.backgroundTasks.collectAsStateWithLifecycle()
                var showBackgroundTasks by remember { mutableStateOf(false) }
                if (showBackgroundTasks) {
                    BackgroundTasksSheet(
                        tasks = backgroundTasks,
                        onStop = vm::stopBackgroundTask,
                        onDismiss = { showBackgroundTasks = false },
                    )
                }
                ChatInput(
                    canContinue = canContinue,
                    onContinueClick = onContinueClick,
                    autoApprove = autoApprove,
                    onToggleAutoApprove = {
                        if (autoApprove) {
                            vm.setAutoApprove(false)
                        } else {
                            showYoloConfirm = true
                        }
                    },
                    conversationId = conversation.id.toString(),
                    onOpenGoal = { showGoalSheet = true },
                    onUpdateSearchMode = { mode ->
                        vm.updateSearch(
                            enableWebSearch = mode == SearchMode.LOCAL,
                            builtInSearch = mode == SearchMode.BUILT_IN,
                        )
                    },
                    onUpdateSearchService = { index ->
                        vm.updateSettings { it.copy(searchServiceSelected = index) }
                    },
                    onStartVoiceMode = onStartVoiceMode,
                    voiceState = voiceState,
                    onStopVoiceMode = vm.voiceSession::stop,
                    state = inputState,
                    messageQueue = messageQueue,
                    onRemoveQueuedMessage = vm::removeQueuedMessage,
                    onBeginEditQueuedMessage = vm::beginEditQueuedMessage,
                    onFinishEditQueuedMessage = vm::finishEditQueuedMessage,
                    onResumeMessageQueue = vm::resumeMessageQueue,
                    runningBackgroundTasks = backgroundTasks.count { it.status == BackgroundShellStatus.RUNNING },
                    onShowBackgroundTasks = { showBackgroundTasks = true },
                    loading = loadingJob != null,
                    settings = setting,
                    assistant = assistant,
                    chatModel = currentChatModel,
                    hazeState = hazeState,
                    completionProviders = completionProviders,
                    onCancelClick = {
                        vm.stopGeneration()
                    },
                    onSendClick = {
                        if (currentChatModel == null) {
                            toaster.show("请先选择模型", type = ToastType.Error)
                            return@ChatInput
                        }
                        if (inputState.isEditing()) {
                            vm.handleMessageEdit(
                                parts = inputState.getContents(),
                                messageId = inputState.editingMessage!!,
                            )
                        } else {
                            chatScrollAnchor.anchorNextUserMessage(conversation.messageNodes)
                            vm.handleMessageSend(inputState.getContents())
                        }
                        inputState.clearInput()
                    },
                    onLongSendClick = {
                        if (inputState.isEditing()) {
                            vm.handleMessageEdit(
                                parts = inputState.getContents(),
                                messageId = inputState.editingMessage!!,
                            )
                        } else {
                            chatScrollAnchor.anchorNextUserMessage(conversation.messageNodes)
                            vm.handleMessageSend(content = inputState.getContents(), answer = false)
                        }
                        inputState.clearInput()
                    },
                    onUpdateChatModel = vm::setChatModel,
                    onUpdateAssistant = vm::updateAssistant,
                    onMoreClick = {
                        showFilesSheet = !showFilesSheet
                    },
                    filesExpanded = showFilesSheet,
                    filesContent = filesPickerContent,
                )
            },
            containerColor = Color.Transparent,
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                ChatList(
                    innerPadding = innerPadding,
                    conversation = conversation,
                    state = chatListState,
                    previewListState = previewListState,
                    selectionState = selectionState,
                    scrollAnchor = chatScrollAnchor,
                    loading = loadingJob != null,
                    compressing = sessionActivity == SessionActivity.Compressing,
                    processingStatus = processingStatus,
                    previewMode = previewMode,
                    onPreviewModeChange = { previewMode = it },
                    settings = setting,
                    hazeState = hazeState,
                    errors = errors,
                    onDismissError = onDismissError,
                    onClearAllErrors = onClearAllErrors,
                    onRegenerate = {
                        chatScrollAnchor.anchorTurnOf(conversation.messageNodes, it.id)
                        vm.regenerateAtMessage(it)
                    },
                    onEdit = {
                        inputState.editingMessage = it.id
                        inputState.setContents(it.parts)
                    },
                    onForkMessage = {
                        scope.launch {
                            val fork = vm.forkMessage(message = it)
                            navigateToChatPage(navController, chatId = fork.id)
                        }
                    },
                    onDelete = {
                        if (loadingJob != null) {
                            vm.showDeleteBlockedWhileGeneratingError()
                        } else {
                            vm.deleteMessage(it)
                        }
                    },
                    onUpdateMessage = { newNode ->
                        vm.selectMessageNode(newNode.id, newNode.selectIndex)
                    },
                    onClickSuggestion = { suggestion ->
                        inputState.exitEditing()
                        inputState.setMessageText(suggestion)
                    },
                    onTranslate = { message, locale ->
                        vm.translateMessage(message, locale)
                    },
                    onClearTranslation = { message ->
                        vm.clearTranslationField(message.id)
                    },
                    onJumpToMessage = { index ->
                        previewMode = false
                        scope.launch {
                            chatListState.requestScrollToItem(index)
                        }
                    },
                    onToolApproval = { toolCallId, approved, reason ->
                        vm.handleToolApproval(toolCallId, approved, reason)
                    },
                    onToolApprovalAlways = { toolCallId, toolName ->
                        vm.handleToolApprovalAlways(toolCallId, toolName)
                    },
                    onToolAnswer = { toolCallId, answer ->
                        vm.handleToolAnswer(toolCallId, answer)
                    },
                    onToggleFavorite = { node ->
                        vm.toggleMessageFavorite(node)
                    },
                    onConversationSystemPromptChange = { newPrompt ->
                        vm.updateConversationSystemPrompt(newPrompt)
                    },
                )
                // 加号面板展开时，点面板外的空白处也收起（以前只能点 X 或返回键）
                if (showFilesSheet) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { showFilesSheet = false },
                    )
                }
            }
        }


    }

}

@Composable
private fun ChatFilesPickerContent(
    inputState: ChatInputState,
    setting: Settings,
    conversation: Conversation,
    assistant: Assistant,
    chatModel: Model?,
    vm: ChatVM,
    attachmentPickerActions: ChatAttachmentPickerActions,
    onStartVoiceMode: () -> Unit,
    onDismiss: () -> Unit,
) {
    val voiceState by vm.voiceSession.state.collectAsStateWithLifecycle()
    var showCompressDialog by remember { mutableStateOf(false) }

    fun dismissAll() {
        showCompressDialog = false
        onDismiss()
    }

    FilesPicker(
        conversation = conversation,
        state = inputState,
        assistant = assistant,
        chatModel = chatModel,
        mcpManager = vm.mcpManager,
        onCompressContext = vm::handleCompressContext,
        onUpdateAssistant = vm::updateAssistant,
        onUpdateWorkspaceCwd = vm::updateWorkspaceCwd,
        onUpdateSearchMode = { mode ->
            vm.updateSearch(
                enableWebSearch = mode == SearchMode.LOCAL,
                builtInSearch = mode == SearchMode.BUILT_IN,
            )
        },
        onUpdateSearchService = { index ->
            vm.updateSettings { it.copy(searchServiceSelected = index) }
        },
        showCompressDialog = showCompressDialog,
        onShowCompressDialogChange = { showCompressDialog = it },
        onDismiss = { dismissAll() },
        onTakePic = attachmentPickerActions.onTakePicture,
        onPickImage = attachmentPickerActions.onPickImage,
        onPickVideo = attachmentPickerActions.onPickVideo,
        onPickAudio = attachmentPickerActions.onPickAudio,
        onPickFile = attachmentPickerActions.onPickFile,
        onSketch = attachmentPickerActions.onSketch,
        onStartVoiceMode = if (
            setting.getSelectedASRProvider()?.supportsServerVadVoiceMode == true &&
            voiceState.phase == VoicePhase.Off
        ) {
            {
                dismissAll()
                onStartVoiceMode()
            }
        } else null,
    )
}

@Composable
private fun TopBar(
    conversation: Conversation,
    drawerState: DrawerState,
    bigScreen: Boolean,
    previewMode: Boolean,
    contextUsage: me.rerere.rikkahub.ui.components.ai.ContextUsage?,
    contextProvider: ProviderSetting?,
    onBack: (() -> Unit)?,
    onNewChat: () -> Unit,
    onToggleOverview: () -> Unit,
    onUpdateTitle: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val titleState = useEditState<String> {
        onUpdateTitle(it)
    }

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = HugeIcons.ArrowLeft01,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            } else if (!bigScreen) {
                IconButton(
                    onClick = {
                        scope.launch { drawerState.open() }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(R.string.a11y_messages),
                    )
                }
            }
        },
        title = {
            val editTitleWarning = stringResource(R.string.chat_page_edit_title_warning)
            Surface(
                onClick = {
                    if (conversation.messageNodes.isNotEmpty()) {
                        titleState.open(conversation.title)
                    } else {
                        toaster.show(editTitleWarning, type = ToastType.Warning)
                    }
                },
                color = Color.Transparent,
            ) {
                Text(
                    text = conversation.title.ifBlank { stringResource(R.string.chat_page_new_chat) },
                    maxLines = 1,
                    style = MaterialTheme.typography.titleMedium,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        actions = {
            contextUsage?.let { usage ->
                ContextMeterButton(
                    usage = usage,
                    provider = contextProvider,
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onToggleOverview) {
                Icon(
                    imageVector = if (previewMode) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.a11y_chat_options),
                )
            }
            IconButton(onClick = onNewChat) {
                Icon(
                    imageVector = Icons.Rounded.AddCircle,
                    contentDescription = stringResource(R.string.chat_page_new_message),
                )
            }
        },
    )
    titleState.EditStateContent { title, onUpdate ->
        AlertDialog(
            onDismissRequest = {
                titleState.dismiss()
            },
            title = {
                Text(stringResource(R.string.chat_page_edit_title))
            },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        titleState.confirm()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        titleState.dismiss()
                    }
                ) {
                    Text(stringResource(R.string.chat_page_cancel))
                }
            }
        )
    }
}
