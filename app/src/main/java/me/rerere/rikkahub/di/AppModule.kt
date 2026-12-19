package me.rerere.rikkahub.di

import com.google.firebase.Firebase
import com.google.firebase.analytics.analytics
import com.google.firebase.crashlytics.crashlytics
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.tools.ChatToolFactory
import me.rerere.rikkahub.data.ai.tools.ToolApprovalDefaults
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.pty.RootPtySessionRegistry
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.scheduled.ScheduledTaskRepository
import me.rerere.rikkahub.scheduled.ScheduledTaskRunner
import me.rerere.rikkahub.scheduled.ScheduledTaskScheduler
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.rikkahub.service.ChatFloatingTracker
import me.rerere.rikkahub.service.ChatNotificationManager
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.service.MediaCreationService
import me.rerere.rikkahub.ui.floating.ChatFloatingWindows
import me.rerere.rikkahub.ui.pages.extensions.workspace.WorkspaceTerminalSessionManager
import me.rerere.rikkahub.utils.EmojiData
import me.rerere.rikkahub.utils.EmojiUtils
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.SoundEffectPlayer
import me.rerere.rikkahub.utils.UpdateChecker
import me.rerere.rikkahub.web.WebServerManager
import me.rerere.tts.provider.TTSManager
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    single<Json> { JsonInstant }

    single {
        AppEventBus()
    }

    single {
        PhoneUseManager()
    }

    // 子智能体：registry 是纯内存的，engine 依赖它 + 会话仓库 + 设置 + appScope + run 台账。
    // 工具授权：永久允许名单 + 全局自动批准（YOLO）
    single { me.rerere.rikkahub.data.preferences.ToolApprovalPreferences(androidContext()) }
    single { me.rerere.rikkahub.subagent.SubAgentRegistry() }
    single { me.rerere.rikkahub.data.agentrun.AgentRunRepository(get()) }
    single {
        me.rerere.rikkahub.subagent.SubAgentEngine(
            registry = get(),
            conversationRepo = get(),
            settingsStore = get(),
            appScope = get(),
            agentRunRepo = get(),
        )
    }

    single {
        RootPtySessionRegistry(androidContext())
    }

    // 定时任务：闹钟调度 + 仓库 + 到点执行那一轮
    single { ScheduledTaskScheduler(androidContext()) }

    single { ScheduledTaskRepository(get(), get(), get()) }

    single { ScheduledTaskRunner(get(), get(), get(), get()) }

    single {
        LocalTools(
            context = get(),
            eventBus = get(),
            ttsManager = get(),
            settingsStore = get(),
            phoneUseManager = get(),
            filesManager = get(),
            subAgentEngine = get(),
            subAgentRegistry = get(),
            okHttpClient = get(),
            skillManager = get(),
            browserPreferences = get(),
            rootPtyRegistry = get(),
            toolApprovalPreferences = get(),
        )
    }

    // 浏览器的子工具开关（DataStore 持久化）
    single { me.rerere.rikkahub.browser.BrowserPreferences(get()) }
    // 浏览器运行时：事件总线、网络钩子、CDP
    single { me.rerere.rikkahub.browser.BrowserEventBus() }
    single { me.rerere.rikkahub.browser.hook.HookRuleStore(maxBodyBytes = 256 * 1024) }
    single { me.rerere.rikkahub.browser.hook.NetworkBodyStore() }
    single { me.rerere.rikkahub.browser.hook.BrowserEvidenceStore(androidContext()) }
    single {
        me.rerere.rikkahub.browser.hook.HookEventPipeline(get(), get(), get(), get()).also { it.start() }
    }
    single { me.rerere.rikkahub.browser.hook.HookInstaller(androidContext(), get(), get()) }
    single { me.rerere.rikkahub.browser.cdp.CdpManager(get(), get(), get()) }

    // Termux 的超时/上限/默认工作目录。构造时会接上持久化，
    // 所以越早注册越好——工具第一次调用就要读它。
    single { me.rerere.rikkahub.data.preferences.TermuxPreferences(get()) }

    single {
        UpdateChecker(
            client = get(),
            appScope = get(),
        )
    }

    single {
        AppScope()
    }

    single<EmojiData> {
        EmojiUtils.loadEmoji(get())
    }

    single {
        TTSManager(get())
    }

    single {
        Firebase.crashlytics
    }

    single {
        Firebase.analytics
    }

    single {
        SoundEffectPlayer(get())
    }

    single {
        WorkspaceTerminalSessionManager(get(), get(), get(), get())
    }

    // 生成通知与业务解耦：ChatService 只发事件，通知由这里消费；
    // createdAtStart 保证进程启动即订阅，否则后台生成的事件会因无订阅者而丢失
    single(createdAtStart = true) {
        ChatNotificationManager(
            context = get(),
            appScope = get(),
            eventBus = get(),
            settingsStore = get(),
        )
    }

    // ChatService 只在后台才用到，延迟创建
    single {
        ChatFloatingTracker(
            appScope = get(),
            lazyChatService = lazy { get() },
            settingsStore = get(),
        )
    }

    // 同上，进程启动即开始监听前后台切换
    single(createdAtStart = true) {
        ChatFloatingWindows(
            context = get(),
            appScope = get(),
            tracker = get(),
            phoneUseManager = get(),
            lazyChatService = lazy { get() },
        )
    }

    single {
        ChatToolFactory(
            context = get(),
            memoryRepository = get(),
            conversationRepository = get(),
            localTools = get(),
            mcpManager = get(),
            skillManager = get(),
            workspaceRepository = get(),
            backgroundShellManager = get(),
            toolApprovalPreferences = get(),
        )
    }

    single {
        BackgroundShellManager(
            context = get(),
            workspaceRepository = get(),
        )
    }

    single {
        ChatRequestFactory(
            context = get(),
            providerManager = get(),
            usageRecorder = get(),
            chatToolFactory = get(),
            memoryRepository = get(),
            templateTransformer = get(),
            workspaceRepository = get(),
        )
    }

    single {
        ChatService(
            context = get(),
            appScope = get(),
            appEventBus = get(),
            settingsStore = get(),
            conversationRepo = get(),
            requestFactory = get(),
            memoryConsolidationScheduler = get(),
            translationHandler = get(),
            metaGenerator = get(),
            mcpManager = get(),
            filesManager = get(),
            folderRepository = get(),
            backgroundShellManager = get(),
            draftStore = get(),
        )
    }

    single {
        MediaCreationService(
            context = get(),
            appScope = get(),
            settingsStore = get(),
            repository = get(),
            manager = get(),
            remoteFileStore = get(),
            okHttpClient = get(),
        )
    }

    single {
        WebServerManager(
            context = get(),
            appScope = get(),
            chatService = get(),
            conversationRepo = get(),
            folderRepo = get(),
            settingsStore = get(),
            filesManager = get()
        )
    }
}
