package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.isFloatingChatWindowOn
import me.rerere.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import me.rerere.tts.provider.TTSManager

class LocalTools(
    private val context: Context,
    private val eventBus: AppEventBus,
    private val ttsManager: TTSManager,
    private val settingsStore: SettingsStore,
    private val phoneUseManager: PhoneUseManager,
    private val filesManager: FilesManager,
    private val subAgentEngine: me.rerere.rikkahub.subagent.SubAgentEngine,
    private val subAgentRegistry: me.rerere.rikkahub.subagent.SubAgentRegistry,
    private val okHttpClient: okhttp3.OkHttpClient,
    private val skillManager: me.rerere.rikkahub.data.skills.SkillManager,
    private val browserPreferences: me.rerere.rikkahub.browser.BrowserPreferences,
    private val rootPtyRegistry: me.rerere.rikkahub.data.pty.RootPtySessionRegistry,
    private val toolApprovalPreferences: me.rerere.rikkahub.data.preferences.ToolApprovalPreferences,
) {
    val javascriptTool by lazy { buildJavascriptTool() }

    val timeTool by lazy { buildTimeInfoTool() }

    val clipboardTool by lazy { buildClipboardTool(context) }

    /**
     * 网页抓取（web_fetch / web_extract）。
     *
     * [getTools] 已经按「全局开关 + 助手级开关」装过一遍；这里给调用方一个按需补装的入口：
     * 会话级工具白名单（子代理预设）点名要这两个工具时，父助手没开 WebFetch 也能拿到。
     * 全局开关仍由调用方判断。
     */
    fun webFetchTools(): List<Tool> = listOf(webFetchTool(okHttpClient), webExtractTool(okHttpClient))

    val ttsTool by lazy { buildTextToSpeechTool(eventBus, ttsManager, settingsStore) }

    val askUserTool by lazy { buildAskUserTool() }

    val screenTimeTool by lazy { buildScreenTimeTool(context, eventBus) }

    val calendarQueryTool by lazy { buildCalendarQueryTool(context) }

    val calendarCreateTool by lazy { buildCalendarCreateTool(context) }

    val chartDisplayTool by lazy { buildChartDisplayTool() }

    // 文件管理器：设备文件系统（含 SAF content://）的读写与检索。
    // 每个工具都过 PathSafetyGuard，工作区之外的路径同样受约束。
    private val fileManagerTools by lazy {
        listOf(
            listFilesTool(),
            readFileTool(),
            writeBinaryFileTool(),
            deleteFileTool(),
            moveFileTool(),
            copyFileTool(),
            createDirectoryTool(),
            fileInfoTool(),
            findFilesTool(),
        )
    }

    // 子智能体：dispatch 需要 engine + 当前的命名 profile 列表，
    // list/get/cancel 只需要 registry。
    // 这几个工具要带上「谁在调」的上下文：subagent_dispatch 靠 callerAssistantId
    // 确定父助手（引擎要用它解析模型/工作区/并发配额）。之前用 lazy 缓存，
    // 构造时拿不到 assistantId，callerContext 恒为 EMPTY，dispatch 必然报
    // "bad parent assistant id"。改为按调用构造。
    private fun subAgentToolsOf(
        invocationContext: me.rerere.rikkahub.data.ai.tools.ToolInvocationContext,
    ) = listOf(
        me.rerere.rikkahub.subagent.subagentDispatchTool(
            engine = subAgentEngine,
            callerContext = invocationContext,
            profiles = settingsStore.settingsFlow.value.subAgents,
        ),
        me.rerere.rikkahub.subagent.subagentListTool(subAgentRegistry),
        me.rerere.rikkahub.subagent.subagentGetTool(subAgentRegistry),
        me.rerere.rikkahub.subagent.subagentCancelTool(subAgentRegistry),
    )

    // Shizuku 那一组共 9 个工具，都只需要一个 Context。
    // 用 lazy 是为了避免每次 getTools 都重新构造一遍 Tool 对象
    // （每个 Tool 都会 build 一遍 JSON schema）。
    // Termux：一次性命令一个，tmux 会话五个（开始/发送/读取/关闭/列表）。
    // 后五个要一起给——模型拿到 start 却没法 send/read 就等于废了。
    private val termuxTools by lazy {
        listOf(
            termuxRunCommandTool(context),
            termuxSessionStartTool(context),
            termuxSessionSendTool(context),
            termuxSessionReadTool(context),
            termuxSessionKillTool(context),
            termuxSessionListTool(context),
        )
    }

    private val shizukuTools by lazy {
        listOf(
            shizukuExecTool(context),
            appForceStopTool(context),
            appDisableTool(context),
            appEnableTool(context),
            appUninstallTool(context),
            appOpsGetTool(context),
            appOpsSetTool(context),
            settingsGetTool(context),
            settingsPutTool(context),
        )
    }

    val phoneUseTool by lazy {
        buildPhoneUseTool(
            ownPackageName = context.packageName,
            manager = phoneUseManager,
            isFloatingWindowOn = { isFloatingChatWindowOn(context, settingsStore.settingsFlow.value) },
            isCheckedInSystem = { isPhoneUseCheckedInSystem(context) },
            saveScreenshot = { bytes ->
                filesManager.createChatFilesByByteArrays(
                    byteArrays = listOf(bytes),
                    displayName = "screenshot.jpg",
                    mimeType = "image/jpeg",
                ).first().toString()
            },
        )
    }

    /**
     * 装配本地工具表。
     *
     * [invocationContext] 说明「谁在调这些工具」：subagent_dispatch 靠它的
     * callerAssistantId 解析父助手，browser_open 靠 isHeadless 决定开可见页面还是
     * 无界面会话。与上游 agents 一致，调用方必须尽量把上下文填全；拿不到时用
     * [me.rerere.rikkahub.data.ai.tools.ToolInvocationContext.EMPTY]，工厂内部按
     * 「我不知道」处理并走保守默认值。
     */
    fun getTools(
        options: List<LocalToolOption>,
        invocationContext: me.rerere.rikkahub.data.ai.tools.ToolInvocationContext =
            me.rerere.rikkahub.data.ai.tools.ToolInvocationContext.EMPTY,
        enabledSkills: Set<String> = emptySet(),
    ): List<Tool> {
        val conversationId = invocationContext.callerConversationId
        val tools = mutableListOf<Tool>()
        if (options.contains(LocalToolOption.JavascriptEngine)) {
            tools.add(javascriptTool)
        }
        if (options.contains(LocalToolOption.TimeInfo)) {
            tools.add(timeTool)
        }
        if (options.contains(LocalToolOption.Clipboard)) {
            tools.add(clipboardTool)
        }
        if (options.contains(LocalToolOption.Tts)) {
            tools.add(ttsTool)
        }
        if (options.contains(LocalToolOption.AskUser)) {
            tools.add(askUserTool)
        }
        if (options.contains(LocalToolOption.ScreenTime)) {
            tools.add(screenTimeTool)
        }
        if (options.contains(LocalToolOption.Calendar)) {
            tools.add(calendarQueryTool)
            tools.add(calendarCreateTool)
        }
        if (options.contains(LocalToolOption.ChartDisplay)) {
            tools.add(chartDisplayTool)
        }
        if (options.contains(LocalToolOption.Files)) {
            tools.addAll(fileManagerTools)
        }
        if (options.contains(LocalToolOption.Root)) {
            tools.add(rootShellTool())
        }
        if (options.contains(LocalToolOption.RootPty)) {
            tools.addAll(ptyTools(rootPtyRegistry))
        }
        if (options.contains(LocalToolOption.Shizuku)) {
            tools.addAll(shizukuTools)
        }
        if (options.contains(LocalToolOption.Termux)) {
            tools.addAll(termuxTools)
        }
        if (options.contains(LocalToolOption.SubAgents)) {
            tools.addAll(subAgentToolsOf(invocationContext))
        }
        // 依赖当前会话 id，不能缓存成 lazy 字段
        if (options.contains(LocalToolOption.HistorySearch)) {
            tools.add(historySearchTool(context, conversationId))
        }
        // 规划与目标：全局常驻，跟助手开了哪些开关无关。
        // key 用会话 id，新建会话时退回 assistant 会由调用方补上；
        // 这里 conversationId 为空就退回 "__default__"，UI 侧也要用同一个 key。
        tools.addAll(me.rerere.rikkahub.data.plan.planTools(conversationId))
        tools.addAll(me.rerere.rikkahub.data.goal.goalTools(conversationId))

        // 浏览器：按子工具开关逐个注册（读工具默认开、写工具默认关）
        if (options.contains(LocalToolOption.Browser)) {
            val browserPrefs = browserPreferences.snapshotBlocking()
            me.rerere.rikkahub.browser.BrowserToolDefaults.ALL_TOOLS.forEach { name ->
                if (browserPrefs[name] == true) {
                    me.rerere.rikkahub.data.ai.tools.local.createBrowserTool(
                        toolName = name,
                        context = context,
                        // 传调用上下文：browser_open 靠它判断该开可见 Activity 还是 headless。
                        // 普通对话 isHeadless=false → 打开浏览器 Activity（有界面）。
                        invocationContext = invocationContext,
                    )?.let { tools.add(it) }
                }
            }
        }
        // 虚拟屏幕：需要 root，工具内部自己检查
        if (options.contains(LocalToolOption.VirtualScreen)) {
            tools.add(virtualScreenTool(context))
        }
        // 技能创作：开开关才给读写四个工具。模型可能一个技能都没勾，
        // 但用户明确要它从零沉淀第一个技能，所以这里独立判断。
        if (options.contains(LocalToolOption.SkillAuthoring)) {
            tools.addAll(
                me.rerere.rikkahub.data.skills.createSkillAuthoringTools(
                    skillManager = skillManager,
                    enabledSkills = enabledSkills,
                )
            )
        }
        // 网页抓取：全局开关（设置 → 搜索）+ 助手级开关，两个都开才注册
        if (settingsStore.settingsFlow.value.enableWebFetchTools &&
            options.contains(LocalToolOption.WebFetch)
        ) {
            tools.add(webFetchTool(okHttpClient))
            tools.add(webExtractTool(okHttpClient))
        }
        // 不支持的渠道和系统版本上，之前在别处开过（比如导入的备份）也不提供
        if (options.contains(LocalToolOption.PhoneUse) && PhoneUseManager.isSupported) {
            tools.add(phoneUseTool)
        }
        return tools
    }
}
