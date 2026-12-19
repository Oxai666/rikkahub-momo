package me.rerere.rikkahub.subagent

import me.rerere.rikkahub.data.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.costguards.TokenBudgetTracker
import me.rerere.rikkahub.data.agentrun.AgentRunKind
import me.rerere.rikkahub.data.agentrun.AgentRunRepository
import me.rerere.rikkahub.data.agentrun.AgentRunStatus
import me.rerere.rikkahub.data.ai.tools.HeadlessConversations
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

private const val TAG = "SubAgentEngine"

/**
 * Turn a wait-for-completion outcome into a stop decision, stopping the still-running
 * generation via [stop] when the wait timed out. Returns true on timeout, false on
 * natural completion. The generation itself is NOT cancelled by withTimeoutOrNull — that
 * only abandons the wait, leaving the LLM call running in ChatService's own session job.
 * Left uncalled, a timed-out sub-agent keeps burning tokens (and, if it later succeeds,
 * races a duplicate parallel run against whatever the parent does next). [stop] is
 * responsible for its own failure handling (see the runCatching wrapper around
 * chatService.stopGeneration at the call site in [SubAgentEngine.executeRun]) — kept out
 * of this pure function so it stays testable without touching android.util.Log, which
 * isn't mocked in this module's plain-JVM unit tests. Split out the same way
 * CronJobWorker.finishRunLlm is, so a JVM test can pin the stop-on-timeout contract
 * without a live ChatService.
 */
internal suspend fun finishSubAgentWait(completed: Boolean, stop: suspend () -> Unit): Boolean {
    if (!completed) {
        stop()
        return true
    }
    return false
}

/**
 * Resolves subagent_dispatch's `model_id` (uuid, provider model id, or display name) against
 * the CHAT-type models of ENABLED providers. #28: `model_id` was parsed, stored and
 * echoed back but never used to pick a model - the sub-agent silently inherited the parent's.
 * That silent fallback is the bug; this resolver fails loudly instead.
 */
internal object SubAgentModelResolver {
    sealed class Result {
        data object Inherit : Result()
        data class Resolved(val modelId: Uuid) : Result()
        data class Failed(val message: String) : Result()
    }

    /**
     * [modelIdInput] null/blank -> [Result.Inherit] (today's behavior unchanged). Otherwise
     * tried in order - uuid exact match, then case-insensitive exact match on [Model.modelId],
     * then case-insensitive exact match on [Model.displayName] - stopping at the first step
     * with any match. Exactly one match at a step resolves; more than one is ambiguous;
     * falling through all three with nothing is unknown. Both failure cases list the
     * candidates as "displayName (providerName) -> uuid" so the caller can retry unambiguously.
     */
    fun resolve(modelIdInput: String?, providers: List<ProviderSetting>): Result {
        if (modelIdInput.isNullOrBlank()) return Result.Inherit

        val chatModels: List<Pair<ProviderSetting, Model>> = providers
            .filter { it.enabled }
            .flatMap { provider -> provider.models.filter { it.type == ModelType.CHAT }.map { provider to it } }

        val asUuid = runCatching { Uuid.parse(modelIdInput) }.getOrNull()
        if (asUuid != null) {
            chatModels.firstOrNull { (_, model) -> model.id == asUuid }
                ?.let { (_, model) -> return Result.Resolved(model.id) }
        }

        val byModelId = chatModels.filter { (_, model) -> model.modelId.equals(modelIdInput, ignoreCase = true) }
        if (byModelId.size == 1) return Result.Resolved(byModelId[0].second.id)
        if (byModelId.size > 1) return Result.Failed(ambiguousMessage(modelIdInput, byModelId))

        val byDisplayName = chatModels.filter { (_, model) -> model.displayName.equals(modelIdInput, ignoreCase = true) }
        if (byDisplayName.size == 1) return Result.Resolved(byDisplayName[0].second.id)
        if (byDisplayName.size > 1) return Result.Failed(ambiguousMessage(modelIdInput, byDisplayName))

        return Result.Failed(unknownMessage(modelIdInput, chatModels))
    }

    private fun candidateLine(candidate: Pair<ProviderSetting, Model>): String {
        val (provider, model) = candidate
        return "${model.displayName} (${provider.name}) -> ${model.id}"
    }

    private fun ambiguousMessage(input: String, matches: List<Pair<ProviderSetting, Model>>): String =
        "model_id \"$input\" matches multiple models - retry with one of these uuids:\n" +
            matches.joinToString("\n") { candidateLine(it) }

    private fun unknownMessage(input: String, available: List<Pair<ProviderSetting, Model>>): String =
        if (available.isEmpty()) {
            "model_id \"$input\" did not match any model, and no chat models are available from enabled providers"
        } else {
            "model_id \"$input\" did not match any model. Available models:\n" +
                available.joinToString("\n") { candidateLine(it) }
        }
}

/**
 * #36: resolves subagent_dispatch's `agent` (a [SubAgentProfile] name) against the
 * user's configured profiles. Mirrors [SubAgentModelResolver]'s contract: no input is not an
 * error (nothing was requested), an unknown or disabled name fails loudly with the list of
 * valid names rather than silently falling back to the parent's model - the same
 * silent-inheritance bug `model_id` had before #28 fixed it.
 */
internal object SubAgentProfileResolver {
    sealed class Result {
        data object NotRequested : Result()
        data class Resolved(val profile: SubAgentProfile) : Result()
        data class Failed(val message: String) : Result()
    }

    /**
     * Profiles eligible for dispatch or for listing in `subagent_dispatch`'s description - a
     * disabled profile is neither resolvable nor discoverable, so it behaves exactly as if it
     * didn't exist. Shared by [resolve] and the tool description built in SubAgentTools.kt so
     * there's a single definition of "eligible" to test.
     */
    fun enabledProfiles(profiles: List<SubAgentProfile>): List<SubAgentProfile> {
        // 内置三个永远可用，排在最前面；用户自定义里同名的丢掉（内置优先，避免重名歧义）
        val builtinNames = SubAgentPresets.all().map { it.name.lowercase() }.toSet()
        return SubAgentPresets.all() + profiles.filter {
            it.enabled && it.name.lowercase() !in builtinNames
        }
    }

    /**
     * [agentName] null/blank -> [Result.NotRequested]. Otherwise matched case-insensitively by
     * [SubAgentProfile.name] against only the ENABLED profiles. More than one enabled profile
     * sharing a name (case-insensitively) is ambiguous and fails loudly naming the duplicate,
     * mirroring [SubAgentModelResolver]'s ambiguous-`model_id` handling - a sub-agent must never
     * silently run on whichever of two same-named profiles happened to come first.
     */
    fun resolve(agentName: String?, profiles: List<SubAgentProfile>): Result {
        if (agentName.isNullOrBlank()) return Result.NotRequested

        // 内置预设优先：用户建了个也叫 explore 的自定义 profile 也不能把它顶掉
        SubAgentPresets.findByName(agentName)?.let { return Result.Resolved(it) }

        val enabled = enabledProfiles(profiles)
        val matches = enabled.filter { it.name.equals(agentName, ignoreCase = true) }
        if (matches.size > 1) {
            return Result.Failed(
                "agent \"$agentName\" matches multiple sub-agent profiles - rename one of these " +
                    "duplicates: " + matches.joinToString(", ") { it.name }
            )
        }
        val match = matches.firstOrNull()
        if (match != null) return Result.Resolved(match)

        return Result.Failed(
            if (enabled.isEmpty()) {
                "agent \"$agentName\" did not match any sub-agent profile, and no profiles are configured"
            } else {
                "agent \"$agentName\" did not match any enabled sub-agent profile. Available: " +
                    enabled.joinToString(", ") { it.name }
            }
        )
    }
}

/**
 * #36: combines `model_id`'s resolution with an `agent` profile's model - `model_id`
 * always wins when it resolved to something (or failed - a bad explicit model_id must surface,
 * not be papered over by falling back to the profile's model). Only when `model_id` was never
 * given ([SubAgentModelResolver.Result.Inherit]) does the profile's model get a chance, and only
 * if [profile] is non-null and its `modelId` is set - otherwise this is a no-op, exactly
 * preserving the behavior before named sub-agent profiles when no agent was requested. Split
 * out as a pure function (same rationale as [finishSubAgentWait]) so the precedence rule is
 * unit-testable without a live
 * [SubAgentEngine].
 */
internal fun resolveSubAgentModel(
    modelResolution: SubAgentModelResolver.Result,
    profile: SubAgentProfile?,
): SubAgentModelResolver.Result = when (modelResolution) {
    is SubAgentModelResolver.Result.Inherit ->
        profile?.modelId?.let { SubAgentModelResolver.Result.Resolved(it) } ?: modelResolution
    else -> modelResolution
}

/**
 * 子代理的生效允许集。
 *
 * 只在 [requestedScope] 上做减法：`["*"]` 表示继承父助手全量（返回 null，不裁剪），
 * 其余情况先把 disallowedTools 与硬黑名单 [SubAgentDefaults.HARD_DENIED_TOOL_NAMES] 减掉。
 * 继承全量那一路没法在这里表达「除了黑名单之外全部」，由
 * [SubAgentToolDenies] 在装配工具表时按会话 id 再减一次——两处合起来黑名单不可突破。
 */
internal fun computeSubAgentToolScope(
    requestedScope: List<String>?,
    disallowedTools: Collection<String>? = null,
): List<String>? {
    if (requestedScope?.contains(SubAgentDefaults.TOOL_SCOPE_INHERIT_ALL) == true) return null
    val blocked = SubAgentDefaults.HARD_DENIED_TOOL_NAMES +
        disallowedTools.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
    val base = requestedScope?.takeIf { it.isNotEmpty() } ?: SubAgentDefaults.DEFAULT_SAFE_TOOL_SCOPE
    return base.filterNot { it in blocked }
}

/**
 * Phase 11 — sub-agent dispatch engine.
 *
 * The engine reuses the existing cron-headless dispatch pattern (mark conv headless,
 * sendMessage, await generation flow's terminal state). It deliberately does NOT
 * re-implement [me.rerere.rikkahub.data.ai.GenerationHandler] — that path is already
 * battle-tested and any duplicate would diverge.
 *
 * Recursion guard: SubAgentEngine refuses to dispatch if the calling conversation is
 * itself headless (i.e. we're already inside a sub-agent / cron / external-automation
 * run). The four `subagent_*` tools are also not registered for headless conversations
 * via the standard tool gating in [me.rerere.rikkahub.data.ai.tools.LocalTools] — but the
 * engine-level check is the load-bearing guard since a misconfigured assistant could
 * still try to call us. v1: no recursion.
 *
 * Concurrency caps:
 *  - Per-assistant cap from [me.rerere.rikkahub.data.model.Assistant.maxConcurrentSubAgents]
 *  - Global cap from [SubAgentDefaults.GLOBAL_CONCURRENCY_CAP]
 *  - Both enforced at dispatch entry — over-cap requests fail fast (background) or block
 *    up to 30s waiting for a slot before failing (foreground, per spec).
 */
class SubAgentEngine(
    private val registry: SubAgentRegistry,
    private val conversationRepo: ConversationRepository,
    private val settingsStore: SettingsStore,
    private val appScope: AppScope,
    /**
     * Phase 24 — unified AgentRun ledger writer. The [SubAgentRegistry] is in-memory only,
     * so a backgrounded sub-agent does NOT survive process death — its registry entry is
     * gone on restart. Writing each sub-agent run to the persistent ledger closes that gap:
     * a run left `running` when the process dies is flipped to `process_lost` by
     * [me.rerere.rikkahub.data.agentrun.AgentRunBootRecovery] on next start, so the user
     * (and `subagent_get`, via the ledger) can see what actually happened. No DI-cycle
     * risk: AgentRunRepository depends only on its DAO.
     */
    private val agentRunRepo: AgentRunRepository,
) {

    /**
     * [ChatService] is resolved lazily via Koin to break the construction cycle:
     *   - [ChatService] constructor takes [LocalTools]
     *   - [LocalTools] constructor takes [SubAgentEngine] (so subagent_dispatch can fire)
     *   - [SubAgentEngine] needs [ChatService] only at dispatch time (sendMessage), so
     *     eager constructor injection here would close the cycle.
     * 和子代理工具装配同一套惰性 Koin 取依赖的写法。
     * Verified post-DI-fix — installed APK reaches MainActivity without crash.
     */
    private val chatService: ChatService by lazy {
        org.koin.java.KoinJavaComponent.getKoin().get<ChatService>()
    }

    /**
     * 同 [chatService] 的惰性 Koin 取用：只为给子代理注入「我被分配了哪个工作区」的上下文，
     * 不值得为它改构造函数动 DI 图（构造函数加参要同步改 [me.rerere.rikkahub.di.RepositoryModule]）。
     */
    private val workspaceRepository: WorkspaceRepository by lazy {
        org.koin.java.KoinJavaComponent.getKoin().get<WorkspaceRepository>()
    }

    /** 子代理会话要归到「子代理」文件夹，取/建文件夹用；同样惰性取，不动构造函数 */
    private val folderRepository: me.rerere.rikkahub.data.repository.FolderRepository by lazy {
        org.koin.java.KoinJavaComponent.getKoin().get<me.rerere.rikkahub.data.repository.FolderRepository>()
    }

    /**
     * Phase 24 — maps a sub-agent run id to its `agent_runs` ledger row id. Populated when
     * the run is dispatched, consulted by [executeRun] / [markTerminal] when transitioning
     * the ledger row, removed when the run reaches a terminal status. A run with no entry
     * here simply skips the ledger write (best-effort — the ledger never breaks a run).
     */
    private val ledgerIds = java.util.concurrent.ConcurrentHashMap<String, String>()

    sealed class DispatchResult {
        data class Ok(val run: SubAgentRun) : DispatchResult()
        data class Reject(val error: String, val detail: String) : DispatchResult()
    }

    /**
     * Dispatch a sub-agent. For foreground runs, blocks until terminal status; for
     * background, returns immediately with a PENDING-then-RUNNING run that the caller
     * can poll via subagent_get.
     */
    suspend fun dispatch(
        parentAssistantId: String,
        parentChatId: String?,
        request: SubAgentRequest,
    ): DispatchResult = withContext(Dispatchers.Default) {
        // Recursion guard: if the caller is in a headless context already (cron job /
        // 已经在 headless 运行里），拒绝。v1 不允许嵌套子代理。
        if (parentChatId != null) {
            val parentUuid = runCatching { Uuid.parse(parentChatId) }.getOrNull()
            if (parentUuid != null && HeadlessConversations.isHeadless(parentUuid)) {
                return@withContext DispatchResult.Reject(
                    "no_recursion",
                    "sub-agent dispatch is not allowed from inside another headless run"
                )
            }
        }
        val validation = SubAgentRequestValidator.validate(request)
        if (validation is SubAgentRequestValidator.Result.Reject) {
            return@withContext DispatchResult.Reject(validation.error, validation.detail)
        }
        val validated = (validation as SubAgentRequestValidator.Result.Ok).request

        // 【工作区参数名字兜底】模型常把 workspace_list 里的 **name** 当 id 传给
        // `subagent_dispatch(workspace=…)`。老路径只认 uuid：非 uuid 的值在
        // resolveRunTargets 里仅记一行日志，随后 executeRun 的
        // `Uuid.parse(workspaceIdOverride)` 把它吞成 null ⇒ 子代理会话丢工作区绑定，
        // createWorkspaceToolsIfReady 直接返回空集 ⇒ 模型「无法完成就只回一段说明」。
        // 这里同步解析：唯一名字命中就地改写为 uuid；解析不了同步 Reject 并列出候选，
        // workspaceId 只认 UUID。上游还支持按名字解析（resolveWorkspaceId），
        // 但 BDCC 的 WorkspaceRepository 没有那个方法——加一个要走一次全表扫描，
        // 而这里传的本来就是 id，先只校验格式，不认名字。
        val cleaned = validated.workspaceId
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                if (runCatching { Uuid.parse(raw) }.isFailure) {
                    return@withContext DispatchResult.Reject(
                        "unknown_workspace",
                        "workspaceId must be a UUID, got: $raw",
                    )
                }
                validated
            }
            ?: validated

        // resume：续接上一次的子代理。先找 run，再决定能不能续
        val resumeSource: SubAgentRun? = cleaned.resumeRunId?.let { rid ->
            val prev = registry.get(rid)
                ?: return@withContext DispatchResult.Reject(
                    "subagent_not_found",
                    "未找到可续接的子代理: $rid",
                )
            if (prev.status == SubAgentStatus.RUNNING || prev.status == SubAgentStatus.PENDING) {
                return@withContext DispatchResult.Reject(
                    "subagent_already_running",
                    "当前正在运行中，无法并发续接: $rid",
                )
            }
            if (prev.childConversationId == null) {
                return@withContext DispatchResult.Reject(
                    "subagent_not_resumable",
                    "这个子代理没有留下可续接的会话: $rid",
                )
            }
            prev
        }
        // 续接沿用上一次的模型 / 工具范围 / 超时 / 轮数 / 黑名单（参数校验里已经挡掉了同时给 agent/tools/model_id）
        val effective = if (resumeSource != null) {
            cleaned.copy(
                modelId = resumeSource.modelId,
                tools = resumeSource.tools,
                timeoutSeconds = resumeSource.timeoutSeconds,
                maxTrips = resumeSource.maxTrips,
                disallowedTools = resumeSource.disallowedTools,
            )
        } else {
            cleaned
        }

        // Concurrency cap. Global first (cheaper), then per-assistant.
        if (registry.globalActiveCount() >= SubAgentDefaults.GLOBAL_CONCURRENCY_CAP) {
            return@withContext DispatchResult.Reject(
                "global_cap_reached",
                "max ${SubAgentDefaults.GLOBAL_CONCURRENCY_CAP} concurrent sub-agents across all assistants"
            )
        }
        val perAssistantCap = currentAssistantCap(parentAssistantId)
        if (registry.activeCountForAssistant(parentAssistantId) >= perAssistantCap) {
            return@withContext DispatchResult.Reject(
                "assistant_cap_reached",
                "this assistant's max_concurrent_sub_agents cap of $perAssistantCap is reached"
            )
        }

        val runId = Uuid.random().toString()
        val now = System.currentTimeMillis()
        val initialRun = SubAgentRun(
            id = runId,
            parentChatId = parentChatId,
            parentAssistantId = parentAssistantId,
            label = cleaned.label?.takeIf { it.isNotBlank() } ?: cleaned.task.take(60),
            task = cleaned.task,
            modelId = cleaned.modelId,
            tools = cleaned.tools,
            runInBackground = cleaned.runInBackground,
            noResult = cleaned.noResult,
            timeoutSeconds = cleaned.timeoutSeconds,
            maxTrips = cleaned.maxTrips,
            status = SubAgentStatus.PENDING,
            startedAtMs = now,
            childConversationId = resumeSource?.childConversationId,
            resumeOf = cleaned.resumeRunId,
            disallowedTools = effective.disallowedTools,
            // 续接时这些回显字段照抄上一次的（会话上的配置没变）
            workspaceId = resumeSource?.workspaceId,
            toolScope = resumeSource?.toolScope,
            elevated = resumeSource?.elevated ?: false,
            sameWorkspaceAsParent = resumeSource?.sameWorkspaceAsParent ?: false,
        )
        registry.addPending(initialRun)

        // Phase 24 — open the cross-pillar ledger row. domain_id is the sub-agent run id.
        // The row starts in `queued` (the execution coroutine hasn't been launched yet);
        // executeRun() flips it to `running`. If the process dies before then, boot
        // recovery flips the stranded `queued` row to `process_lost`.
        val ledgerId = openLedgerRow(
            runId = runId,
            parentChatId = parentChatId,
            parentAssistantId = parentAssistantId,
            label = initialRun.label,
            runInBackground = cleaned.runInBackground,
        )
        if (ledgerId != null) ledgerIds[runId] = ledgerId

        val executionJob = appScope.launch(Dispatchers.IO) {
            executeRun(
                runId = runId,
                parentAssistantId = parentAssistantId,
                parentChatId = parentChatId,
                request = effective,
                resumeConversationId = resumeSource?.childConversationId
                    ?.let { runCatching { Uuid.parse(it) }.getOrNull() },
            )
        }
        registry.setJob(runId, executionJob)

        if (effective.runInBackground) {
            // Return immediately; final status delivered via registry observation.
            DispatchResult.Ok(registry.get(runId) ?: initialRun)
        } else {
            // 前台等结果。但「转到后台」要能把这段等待打断而不杀掉子代理：
            // detach 信号在 job 结束 或 registry.moveToBackground() 时完成，二者谁先到都行。
            val detach = CompletableDeferred<Unit>()
            registry.setDetachSignal(runId, detach)
            val finishWatcher = appScope.launch {
                try {
                    executionJob.join()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AppLog.w(TAG, "foreground sub-agent join failed for $runId", t)
                }
                detach.complete(Unit)
            }
            try {
                detach.await()
            } finally {
                registry.clearDetachSignal(runId)
                finishWatcher.cancel()
            }
            DispatchResult.Ok(registry.get(runId) ?: initialRun)
        }
    }

    /**
     * 深挖-C4：ledger 只是 best-effort（见类注释），open 抛错不能逃出 dispatch——
     * 此前会丢下 PENDING 条目且无 ledger 行。失败记一条日志后返回 null 继续跑；
     * ledgerIds 无条目时 executeRun/markTerminal 的 ledger 写入自动跳过。
     * 单独抽成函数也是为了不把 dispatch 的圈复杂度再推高。
     */
    private suspend fun openLedgerRow(
        runId: String,
        parentChatId: String?,
        parentAssistantId: String,
        label: String,
        runInBackground: Boolean,
    ): String? {
        return try {
            agentRunRepo.open(
                kind = AgentRunKind.SubAgent,
                domainId = runId,
                parentRunId = parentChatId,
                status = AgentRunStatus.queued,
                metadata = buildJsonObject {
                    put("label", label)
                    put("parent_assistant_id", parentAssistantId)
                    put("run_in_background", runInBackground)
                },
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppLog.w(TAG, "sub-agent ledger open failed for $runId, continuing without ledger", t)
            null
        }
    }

    private suspend fun currentAssistantCap(parentAssistantId: String): Int {
        val asstUuid = runCatching { Uuid.parse(parentAssistantId) }.getOrNull() ?: return SubAgentDefaults.MAX_PER_ASSISTANT_CAP
        val settings = settingsStore.settingsFlow.first()
        val asst = settings.assistants.firstOrNull { it.id == asstUuid }
            ?: return SubAgentDefaults.MAX_PER_ASSISTANT_CAP
        return asst.maxConcurrentSubAgents.coerceIn(
            SubAgentDefaults.MIN_PER_ASSISTANT_CAP,
            SubAgentDefaults.MAX_PER_ASSISTANT_CAP,
        )
    }

    /** executeRun 的目标解析结果：模型 / 工作区 / 工具白名单 / 生效任务文本。 */
    private sealed class RunTargets {
        data class Ready(
            val chatModelId: Uuid?,
            val workspaceId: String?,
            val toolScope: List<String>?,
            val elevated: Boolean,
            val sameWorkspaceAsParent: Boolean,
            val effectiveTask: String,
            /** 子代理宪法/配置提示词——写入会话级 customSystemPrompt（真正的 system prompt）。 */
            val systemPrompt: String?,
            /** 本次派发要减掉的工具名（硬黑名单 + disallowedTools），装配工具表时再减一次 */
            val deniedTools: Set<String>,
        ) : RunTargets()

        data class Rejected(val message: String) : RunTargets()
    }

    /**
     * 「继承父助手」（request.model_id 与 profile.modelId 均未给）时，子代理该用哪个模型。
     * 与生成链 [ChatService.handleMessageComplete] 同口径：会话级（助手允许时）>
     * 助手级 > 全局默认。
     *
     * 【为何不能直接给 null】父模型的常见选法是聊天页选择器——它只写
     * `conversation.chatModelId`（e2b run28 的 P7 走的就是这条路，助手级/全局两级
     * 均为 null）。子代理会话若 `chatModelId=null`，生成链一路解析到全局默认仍为
     * null → `IllegalStateException("No chat model selected")` 被 `sendMessageNow`
     * 的 catch 吞掉 → 0 trips / 0 tokens 空跑：旧代码误判 SUCCEEDED 空 result，
     * 补丁 A 把它翻成真 FAILED，但根因是这条继承断链——在此补上。
     */
    private suspend fun resolveInheritedChatModelId(
        parentAssistant: Assistant?,
        parentChatId: String?,
        settings: Settings,
    ): Uuid? {
        val parentConversationModelId = parentChatId
            ?.let { runCatching { Uuid.parse(it) }.getOrNull() }
            ?.let { conversationRepo.getConversationById(it) }
            ?.chatModelId
            ?.takeIf { parentAssistant?.allowPerConversationModel == true }
        return parentConversationModelId
            ?: parentAssistant?.chatModelId
            ?: settings.chatModelId
    }

    /**
     * 解析子代理的运行目标（agent profile → 模型 → 会话级作用域 → 任务文本）。
     * 抽成独立函数只为让 [executeRun] 的主流程保持可读：解析失败分三类原因，堆在一起
     * 会让分支数超出静态检查门限（detekt CyclomaticComplexMethod）。
     *
     * 优先级：显式 request > agent profile > 父会话的生效模型（null/空 = 继承，见
     * [resolveInheritedChatModelId]）。
     */
    // 目标解析是一条线性判定链（工作区 id/名字、父助手、模型继承），拆开会把同一口径割裂成多段。
    @Suppress("CyclomaticComplexMethod")
    private suspend fun resolveRunTargets(
        request: SubAgentRequest,
        parentAssistantId: Uuid,
        parentChatId: String?,
    ): RunTargets {
        val settings = settingsStore.settingsFlow.first()
        val parentAssistant = settings.assistants.firstOrNull { it.id == parentAssistantId }
        val profile = when (
            val r = SubAgentProfileResolver.resolve(request.agentName, settings.subAgents)
        ) {
            // 不填 agent 走内置 explore（只读探索），不再落到「继承父助手」那条路
            is SubAgentProfileResolver.Result.NotRequested -> SubAgentPresets.defaultProfile()
            is SubAgentProfileResolver.Result.Resolved -> r.profile
            is SubAgentProfileResolver.Result.Failed -> return RunTargets.Rejected(r.message)
        }
        // model_id 先解析，缺省时回落到 profile 的模型；都未给则继承父会话的生效模型
        // （resolveInheritedChatModelId：与生成链同口径，杜绝 0-token 空跑）。
        val chatModelId = when (
            val r = resolveSubAgentModel(
                SubAgentModelResolver.resolve(request.modelId, settings.providers),
                profile,
            )
        ) {
            is SubAgentModelResolver.Result.Inherit ->
                resolveInheritedChatModelId(parentAssistant, parentChatId, settings)
            is SubAgentModelResolver.Result.Resolved -> r.modelId
            is SubAgentModelResolver.Result.Failed -> return RunTargets.Rejected(r.message)
        }
        // B1 会话级作用域：显式 request > profile > **全局默认子代理工作区** > 父助手。
        // 子代理因此可以只拿"本地读写 + 搜索"类工具，并跑在独立工作区里。
        // 内置预设绑的工作区（设置页给 explore / plan / coder 各自绑的那个）：
        // 优先级 显式 request > profile 自己的 > 内置预设绑的 > 全局默认子代理工作区 > 父助手
        val presetWorkspaceId = SubAgentPresets.findByName(profile?.name)
            ?.let { settings.subAgentPresetWorkspaces[it.name]?.toString() }
        val workspaceId = request.workspaceId?.takeIf { it.isNotBlank() }
            ?: profile?.workspaceId?.toString()
            ?: presetWorkspaceId
            ?: settings.subAgentDefaultWorkspaceId?.toString()
        if (workspaceId != null && runCatching { Uuid.parse(workspaceId) }.isFailure) {
            AppLog.i(TAG, "ignoring unparseable sub-agent workspace id: $workspaceId")
        }
        // B1 会话级作用域：默认**收敛为只读集**（headless 工具调用是自动批准的，不能默认给全量）。
        // 优先级：request.tools > profile.toolScope；显式声明 `*` 表示继承父助手全量（逃生口）。
        val requestedScope = request.tools?.takeIf { it.isNotEmpty() } ?: profile?.toolScope
        // disallowedTools 只做减法；硬黑名单不可被 ["*"] 突破，所以两者并一起减
        val disallowed = (request.disallowedTools ?: profile?.disallowedTools).orEmpty()
        val deniedTools = SubAgentDefaults.HARD_DENIED_TOOL_NAMES + disallowed.toSet()
        val toolScope = computeSubAgentToolScope(requestedScope, disallowed)
        // 提权判定：继承全量，或作用域内含任一写/执行类工具。
        val elevated = toolScope == null || toolScope.any { it in SubAgentDefaults.ELEVATED_TOOL_NAMES }
        // profile 的系统提示词优先；否则用内置默认。
        // 【为何必要】子代理会话用的是**父助手**（继承其系统提示词，含父助手的汇报纪律），
        // 而子代理只需要一个最终结论 → 在此前置一份“子代理宪法”（含“不要逐段播报进度”）。
        //
        // 【工作区上下文 · 修复「没有产物 / 只回一句话」】
        // `ChatToolFactory.createWorkspaceToolsIfReady` 只在 shellStatus == READY 时注入
        // workspace_* 工具：工作区未就绪（没装 rootfs / 安装中 / BROKEN）时子代理**一个文件工具都没有**。
        // 而此前子代理的 system prompt 里完全没有提及工作区，模型只知道“任务做不了”，
        // 于是按默认宪法「无法完成就只回一段说明」收尾 —— 用户看到的就是「零产物 + 一句话」。
        // 这里复用主聊天同一份提示（buildWorkspaceReminder），让子代理明确知道：
        // 自己被分配到哪个工作区、它的发行版/路径约定、以及未就绪时该怎么让用户把它变就绪。
        // 生效工作区必须**先**算出来，再拼提示词。
        // 之前顺序反了：prompt 只看 request/profile 显式指定的 workspaceId，
        // 而真正的生效工作区是 workspaceId ?: 父助手的工作区。于是「子代理没单独绑、
        // 继承父助手工作区」这条最常见的路径，prompt 里一段 <workspace> 都没有 ——
        // 模型不知道自己有个沙箱，遇到需要落盘的活儿就按宪法收尾成「做不了」，
        // 用户看到的就是零产物 + 一句话。
        val parentWorkspaceId = parentAssistant?.workspaceId?.toString()
        val effectiveWorkspaceId = workspaceId ?: parentWorkspaceId
        val workspacePrompt = effectiveWorkspaceId
            ?.let { id ->
                runCatching { workspaceRepository.getById(id) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
            ?.let { ws -> subAgentWorkspacePrompt(ws) }
        // 优先级：本次派发显式给的 system_prompt > profile 里配的 > 内置宪法。
        // request.systemPrompt 之前一直是死参数 —— subagent_dispatch 的 system_prompt
        // 参数被解析、存进 SubAgentRequest，然后没人读，填了也白填。
        val basePrompt = listOfNotNull(
            request.systemPrompt?.trim()?.takeIf { it.isNotEmpty() }
                ?: profile?.systemPrompt?.trim()?.takeIf { it.isNotEmpty() }
                ?: SubAgentDefaults.DEFAULT_SYSTEM_PROMPT,
            workspacePrompt,
        ).joinToString("\n\n")
        // 提示词不再拼进任务文本：它走会话级 system prompt（见 RunTargets.Ready.systemPrompt），
        // 否则只是「用户消息前缀」，权重低、约束不住（两次仍带过程叙述）。
        val effectiveTask = request.task
        // A-9 互踩可见化：子代理的生效工作区 == 父助手绑定的工作区时标出风险。
        // 注意：父子**都未绑定**不算共享 —— 那时 `createWorkspaceToolsIfReady` 根本不注入
        // workspace_* 工具（id 为空即返回空集），双方没有可互踩的工作区。
        val sameWorkspaceAsParent =
            effectiveWorkspaceId != null && effectiveWorkspaceId == parentWorkspaceId
        return RunTargets.Ready(
            chatModelId = chatModelId,
            workspaceId = workspaceId,
            toolScope = toolScope,
            elevated = elevated,
            sameWorkspaceAsParent = sameWorkspaceAsParent,
            effectiveTask = effectiveTask,
            systemPrompt = basePrompt,
            deniedTools = deniedTools,
        )
    }

    private suspend fun executeRun(
        runId: String,
        parentAssistantId: String,
        parentChatId: String?,
        request: SubAgentRequest,
        /** resume：要接着跑的会话 id；null = 新建一个子代理会话 */
        resumeConversationId: Uuid? = null,
    ) {
        registry.update(runId) { it.copy(status = SubAgentStatus.RUNNING) }
        ledgerIds[runId]?.let { agentRunRepo.setStatus(it, AgentRunStatus.running) }
        // 深挖-C4：前置段（目标解析/建会话/入库/初始化/headless 标记）原本在 try 之外，
        // 一旦抛错直接逃出 executeRun：run 永久卡在 RUNNING（ledger 行亦然），
        // 且 globalActiveCount 永久占位。把整段移入 try，兜底进 catch → markTerminal(FAILED)。
        var headlessConvId: Uuid? = null
        try {

            val parentAsstUuid = runCatching { Uuid.parse(parentAssistantId) }.getOrNull()
                ?: run {
                    markTerminal(runId, SubAgentStatus.FAILED, "bad parent assistant id")
                    return
                }
            val convId: Uuid
            val effectiveTask: String
            if (resumeConversationId != null) {
                // 续接：模型 / 工具范围 / 系统提示 / 工作区都是上次配好在会话上的，只往里追加一条消息
                val existing = conversationRepo.getConversationById(resumeConversationId)
                    ?: run {
                        markTerminal(runId, SubAgentStatus.FAILED, "resume: child conversation not found")
                        postRunResultToParent(parentChatId, registry.get(runId))
                        return
                    }
                convId = existing.id
                effectiveTask = request.task
                SubAgentToolDenies.register(convId, request.disallowedTools.orEmpty())
            } else {
                val targets = when (val resolution = resolveRunTargets(request, parentAsstUuid, parentChatId)) {
                    is RunTargets.Rejected -> {
                        markTerminal(runId, SubAgentStatus.FAILED, resolution.message)
                        return
                    }
                    is RunTargets.Ready -> resolution
                }
                // 生效作用域/风险标记始终回写一次（toolScope 现在默认非空，无需再判空）
                registry.update(runId) {
                    it.copy(
                        workspaceId = targets.workspaceId,
                        toolScope = targets.toolScope,
                        elevated = targets.elevated,
                        sameWorkspaceAsParent = targets.sameWorkspaceAsParent,
                        disallowedTools = targets.deniedTools.toList(),
                    )
                }
                // 子代理会话自动放进「子代理」文件夹（没有就建一个），
                // 不然每次派发都在主聊天的「聊天」列表里多一条子代理对话，把主聊天挤没了
                val subAgentFolderId = runCatching {
                    folderRepository.findOrCreateByName(
                        parentAsstUuid,
                        SubAgentDefaults.CONVERSATION_FOLDER_NAME,
                    ).id
                }.onFailure { AppLog.w(TAG, "子代理文件夹创建失败，会话不进文件夹", it) }
                    .getOrNull()
                val conv = Conversation.ofId(
                    id = Uuid.random(),
                    assistantId = parentAsstUuid,
                    newConversation = true,
                ).copy(
                    title = "[Sub-agent] ${request.label?.take(40) ?: request.task.take(40)}",
                    folderId = subAgentFolderId,
                    chatModelId = targets.chatModelId,
                    workspaceIdOverride = targets.workspaceId?.let { raw ->
                        runCatching { Uuid.parse(raw) }.getOrNull()
                    },
                    toolScopeOverride = targets.toolScope,
                    // B2：max_trips 真正生效——映射为本次子代理会话的生成步数上限。
                    maxToolStepsOverride = request.maxTrips,
                    // 子代理宪法/配置提示词：作为会话级 system prompt（覆盖父助手提示词）。
                    customSystemPrompt = targets.systemPrompt,
                    isSubAgentRun = true,
                )
                conversationRepo.insertConversation(conv)
                convId = conv.id
                effectiveTask = targets.effectiveTask
                // 记下会话 id，resume 靠它找回上下文
                registry.update(runId) { it.copy(childConversationId = convId.toString()) }
                // 硬黑名单 + disallowedTools：装配工具表时按会话 id 再减一次（["*"] 也突破不了）
                SubAgentToolDenies.register(convId, targets.deniedTools)
            }
            headlessConvId = convId
            chatService.initializeConversation(convId)
            HeadlessConversations.mark(convId)
            // Prepend a wrap-up instruction. Some models naturally write a summary paragraph
            // after their tool-call sequence; others stop after the last tool result and emit
            // no closing text. Without explicit text the parent has nothing to harvest and
            // the sub-agent's findings are lost.
            val taskWithWrapup = buildString {
                append(effectiveTask)
                appendLine()
                appendLine()
                append("When you have finished, end with one short paragraph in plain text that summarises what you did and what you found. Do NOT stop on a tool call — finish with assistant text. The dispatcher harvests only your final text reply, so this paragraph is the entire response the parent sees.")
            }
            chatService.sendMessage(convId, listOf(UIMessagePart.Text(taskWithWrapup)))
            // The naive form `withTimeoutOrNull { …first { it == null } }` followed by a
            // `finished == null` check is BROKEN: `.first { it == null }` returns the matched
            // value — which IS null on successful completion (the Job? went to null when the
            // LLM finished). So `finished == null` was true on BOTH timeout AND success, and
            // every sub-agent looked TIMED_OUT despite actually finishing. Use a Unit sentinel
            // so the two outcomes are distinguishable.
            val completed: Unit? = withTimeoutOrNull(request.timeoutSeconds * 1000L) {
                chatService.getGenerationJobStateFlow(convId).first { it == null }
                Unit
            }
            val timedOut = finishSubAgentWait(completed = completed != null) {
                runCatching { chatService.stopGeneration(convId) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        AppLog.w(TAG, "sub-agent timeout: stopGeneration failed for $runId", it)
                    }
            }
            if (timedOut) {
                markTerminal(runId, SubAgentStatus.TIMED_OUT, "exceeded ${request.timeoutSeconds}-second cap")
                postRunResultToParent(parentChatId, registry.get(runId))
                return
            }
            // Harvest the assistant's final text from the conversation. Best-effort —
            // we read the latest persisted state of the conversation and concatenate any
            // text parts from the last assistant message. This mirrors how the
            // CronJobWorker treats LLM-mode jobs.
            val finalText = harvestFinalText(convId)
            // B2 用量回传：子代理本身就是一次会话，直接聚合它自己的 usage（父会话不受影响）。
            val usage = measureRunUsage(convId)
            // 修复：子代理 LLM 执行空转不得判 SUCCEEDED。
            // 失效链（发送异常被吞时协程正常结束）：ChatService.sendMessageNow 的 catch
            // 吞掉发送异常（只 addError 不 rethrow），协程「正常」结束 → 下方 withTimeoutOrNull
            // 的 first { it == null } 立即满足 → harvest 空文本 → 旧代码判 SUCCEEDED 空 result
            // 回传父模型（表现为极短时间内 SUCCEEDED、0 trips、0 tokens、空 result）。
            // 空执行判 FAILED，父模型与用户才能看到真实失败并可重试/换模型。
            if (finalText.isBlank()) {
                markTerminal(
                    runId,
                    SubAgentStatus.FAILED,
                    "sub-agent LLM run produced no output (trips=${usage.trips}, " +
                        "tokensIn=${usage.inputTokens}); check the sub-agent model/provider " +
                        "(app log tag: msg-fail conv=...)",
                )
                postRunResultToParent(parentChatId, registry.get(runId))
                return
            }
            registry.update(runId) {
                it.copy(
                    status = SubAgentStatus.SUCCEEDED,
                    result = finalText,
                    finishedAtMs = System.currentTimeMillis(),
                    tokensIn = usage.inputTokens,
                    tokensOut = usage.outputTokens,
                    tokensCached = usage.cachedTokens,
                    tripCount = usage.trips,
                )
            }
            ledgerIds.remove(runId)?.let {
                agentRunRepo.markTerminal(it, AgentRunStatus.succeeded)
            }
            postRunResultToParent(parentChatId, registry.get(runId))
        } catch (t: Throwable) {
            AppLog.e(TAG, "sub-agent run failed", t)
            // CancellationException → CANCELLED, anything else → FAILED.
            val terminal = if (t is kotlinx.coroutines.CancellationException) SubAgentStatus.CANCELLED else SubAgentStatus.FAILED
            markTerminal(runId, terminal, "${t::class.simpleName}: ${t.message.orEmpty()}")
            postRunResultToParent(parentChatId, registry.get(runId))
        } finally {
            headlessConvId?.let {
                HeadlessConversations.unmark(it)
                SubAgentToolDenies.clear(it)
            }
            registry.clearJob(runId)
        }
    }

    private suspend fun markTerminal(runId: String, status: SubAgentStatus, error: String?) {
        registry.update(runId) {
            it.copy(
                status = status,
                error = error,
                finishedAtMs = System.currentTimeMillis(),
            )
        }
        // Phase 24 — mirror the terminal status into the cross-pillar ledger. TIMED_OUT and
        // FAILED both map to `failed`; CANCELLED maps to `cancelled`. (SUCCEEDED never
        // routes through here — it transitions the ledger row inline in executeRun.)
        ledgerIds.remove(runId)?.let { ledgerId ->
            val ledgerStatus = when (status) {
                SubAgentStatus.CANCELLED -> AgentRunStatus.cancelled
                SubAgentStatus.SUCCEEDED -> AgentRunStatus.succeeded
                else -> AgentRunStatus.failed
            }
            agentRunRepo.markTerminal(ledgerId, ledgerStatus, error)
        }
    }

    /**
     * Wake the parent conversation when a backgrounded sub-agent finishes — the parent's
     * LLM gets a synthetic user message describing the completion and naturally synthesises
     * a reply. Without this, the parent has no way to know the sub-agent finished except by
     * the user manually asking "what happened?".
     *
     * Skip rules:
     *  - Foreground runs: dispatch is synchronous (executionJob.join() in dispatch()), so the
     *    tool result already carries the final state. No wake needed.
     *  - Parents in headless mode: would loop / fork weirdly with cron + sub-agent + workflow
     *    runs. The parent must be a regular interactive (in-app or Telegram-bot) conversation.
     *  - parentChatId / runs missing: defensive.
     *
     * Cancellation hygiene: ChatService.sendMessage cancels any in-flight generation in the
     * target conversation. To avoid stomping on a turn the user is engaged with, we wait up
     * to 5 minutes for the parent to be idle before posting. After 5 minutes we post anyway
     * — better to interrupt than to silently lose the completion.
     */
    /**
     * 把子代理的终态回执投递到父会话。
     *
     * 投递策略：
     *  - **不再轮询等父会话空闲**：[me.rerere.rikkahub.service.ChatService.sendMessage] 自身
     *    已带排队语义——会话忙则 enqueue（不打断本轮，本轮结束自动派发队首），空闲则立即发。
     *    此前的「等空闲最多 5 分钟」是排队机制出现之前写的，只会造成滞后（极端情况还要靠
     *    超时兜底硬发，反而打断）。
     *  - **前台派发也投**（此前只有后台投）：前台结果虽已作为工具返回值交给父助手，但在会话
     *    里留一条记录便于回溯；前台时父会话正在生成 → 自动入队，不会打断。
     *  - `answer`：后台 = true（唤醒父助手继续处理该结果）；前台 = false（只留痕，不再多跑一轮）。
     *  - 消息体带**本次用量**（in/cached/out + 回合数 + 耗时）：此前只回状态与结果，消耗看不见。
     */
    private suspend fun postRunResultToParent(parentChatId: String?, run: SubAgentRun?) {
        if (parentChatId == null || run == null) return
        // 用户手动从「转到后台」挪过去的 run：不要回执（多一条消息还要再叫醒模型，纯噪音）
        if (run.suppressReceipt) return
        // 设置在本函数内自行读取：`settings` 是 executeRun/其它私有函数的局部变量，不在此作用域；
        // 而 settingsStore 是类属性，取一次即可（也省掉给私有函数穿参数）。
        val settings = settingsStore.settingsFlow.first()
        // 前台派发默认不回执（结果已在工具返回值里，再投会重复）；用户可在设置里开启留痕。
        // 后台派发始终回执。
        if (!run.runInBackground && !settings.subAgentForegroundReceipt) return
        val parentUuid = runCatching { Uuid.parse(parentChatId) }.getOrNull() ?: return
        if (HeadlessConversations.isHeadless(parentUuid)) return

        // finishedAtMs 可空（Long?），必须在计算前显式判空。
        val finishedMs = run.finishedAtMs
        val elapsedSec = if (finishedMs != null && run.startedAtMs > 0) {
            String.format(java.util.Locale.US, "%.1f", (finishedMs - run.startedAtMs) / 1000.0)
        } else {
            null
        }
        val message = buildString {
            appendLine("[Sub-agent ${run.label} — ${run.status.name}]")
            appendLine(
                "Usage: in ${run.tokensIn} (cached ${run.tokensCached}) / out ${run.tokensOut}" +
                    " · ${run.tripCount} rounds" +
                    (elapsedSec?.let { " · took ${it}s" } ?: ""),
            )
            run.error?.takeIf { it.isNotBlank() }?.let {
                appendLine("Error: $it")
            }
            if (!run.noResult) {
                run.result?.takeIf { it.isNotBlank() }?.let {
                    appendLine()
                    append(it)
                }
            }
        }.trimEnd()

        runCatching {
            chatService.sendMessage(
                parentUuid,
                listOf(UIMessagePart.Text(message)),
                answer = run.runInBackground,
            )
        }.onFailure { if (it is CancellationException) throw it }
            .onFailure {
                AppLog.w(TAG, "failed to notify parent $parentChatId of subagent completion", it)
            }
    }

    /** B2：子代理 run 的用量快照（输入/输出/命中缓存 + trip 数）。 */
    private data class RunUsage(
        val inputTokens: Long = 0,
        val outputTokens: Long = 0,
        val cachedTokens: Long = 0,
        val trips: Int = 0,
    )

    /**
     * 聚合子代理会话自己的 token 用量。父会话的统计（[TokenBudgetTracker] 按 Conversation 聚合）
     * 因此天然不受影响——子代理开销单独可见，不会污染父会话的上下文预算。
     * tripCount = 该会话里生成过的 assistant 轮数（含最终总结轮），对应用户侧"跑了几个回合"。
     */
    private suspend fun measureRunUsage(conversationId: Uuid): RunUsage {
        return runCatching {
            val conv = conversationRepo.getConversationById(conversationId) ?: return@runCatching RunUsage()
            val totals = TokenBudgetTracker.aggregate(conv)
            val trips = conv.messageNodes.count { node ->
                node.messages.getOrNull(node.selectIndex)?.role?.name?.equals("assistant", ignoreCase = true) == true
            }
            RunUsage(
                inputTokens = totals.inputTokens,
                outputTokens = totals.outputTokens,
                cachedTokens = totals.cachedTokens,
                trips = trips,
            )
        }.onFailure { if (it is CancellationException) throw it }
            .getOrDefault(RunUsage())
    }

    private suspend fun harvestFinalText(conversationId: Uuid): String {
        // The Conversation persisted by the generation pipeline contains the full message
        // history (messageNodes). Each MessageNode holds parallel branches in
        // `messages: List<UIMessage>` keyed by `selectIndex`. Walk the currently-selected
        // branch and pull text from the last assistant message — that's the sub-agent's
        // final summary.
        //
        // Robustness: if the last assistant message has NO Text part (some models stop
        // after a tool call and emit no closing text), walk back through previous assistant
        // messages and concatenate their Text parts so we don't return empty. Better to
        // surface partial intermediate text than to return "" and lose the sub-agent's
        // work entirely.
        return runCatching {
            val conv = conversationRepo.getConversationById(conversationId) ?: return@runCatching ""
            val selectedMessages = conv.messageNodes.mapNotNull { node ->
                node.messages.getOrNull(node.selectIndex)
            }
            val assistantMessages = selectedMessages.filter { msg ->
                msg.role.name.equals("assistant", ignoreCase = true)
            }
            if (assistantMessages.isEmpty()) return@runCatching ""

            // Try the last assistant message's text first.
            val lastTexts = assistantMessages.last().parts
                .filterIsInstance<UIMessagePart.Text>()
                .joinToString("\n") { it.text }
                .trim()
            if (lastTexts.isNotBlank()) return@runCatching lastTexts

            // Fallback: collect text from all assistant messages (preserve order).
            assistantMessages
                .flatMap { it.parts.filterIsInstance<UIMessagePart.Text>() }
                .joinToString("\n") { it.text }
                .trim()
        }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault("")
    }
}

/**
 * 给子代理的 workspace 提示（精简版）。
 *
 * 上游有一份完整的 buildWorkspaceReminder，但那一版依赖 WorkspaceLayout、
 * ShellStatus、远程主机摘要等一堆东西，而 BDCC 的 WorkspaceReminderTransformer
 * 是另一个分支的写法，函数集对不上。
 *
 * 子代理这边真正需要的只有三件事：分配到哪个工作区、文件挂在哪、
 * 工作区没就绪时该怎么办。写清楚这三条就够了。
 */
private fun subAgentWorkspacePrompt(ws: me.rerere.rikkahub.data.db.entity.WorkspaceEntity): String =
    buildString {
        appendLine("<workspace>")
        appendLine("You are assigned to the Linux workspace \"${ws.name}\".")
        appendLine("- Its files area is mounted at `/workspace`; that is your working directory.")
        appendLine("- All workspace tool paths must be absolute and inside the rootfs (e.g. `/workspace/notes.md`).")
        appendLine("- For files outside the rootfs (shared storage, content:// URIs), use device tools instead.")
        appendLine(
            "- You have file tools for this workspace: `workspace_list_files` (list a directory), " +
                "`workspace_read_file`, `workspace_write_file`, `workspace_edit_file` and " +
                "`workspace_shell` (only when they are in your tool list — your scope decides). " +
                "Create the files the task asks for instead of only describing them."
        )
        appendLine(
            "- If a tool you need is not in your tool list, name it explicitly in your final " +
                "summary; do not silently downgrade the task into a plan."
        )
        appendLine(
            "- If the workspace is not ready (no shell, or not installed yet), say so plainly " +
                "and tell the parent what to fix; do not pretend to have run anything."
        )
        appendLine("</workspace>")
    }
