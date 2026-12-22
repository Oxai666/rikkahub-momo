package me.rerere.rikkahub.data.plan

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 计划存储。
 *
 * 持久化用 JSON 文件（`files/agent-state/plans.json`），跟 [me.rerere.rikkahub.data.goal.GoalStore]
 * 一个思路：数据量小（最多 12 步），走 Room 要加 entity + Migration 不值当。
 *
 * 计划是「当前任务的进度检查表」：跨回合保留（AI 刚 update_plan 完这一轮就结束的情况
 * 很常见），全部步骤 completed 时 ChatService.runTurn 收尾才清掉；进程被杀、重进 App
 * 后从磁盘读回来接着显示。会话被删除时由 ChatService.deleteConversation 清掉。
 */
object PlanStore {

    private const val TAG = "PlanStore"
    private const val DIR = "agent-state"
    private const val FILE = "plans.json"

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val plans = ConcurrentHashMap<String, PlanSnapshot>()
    private val flows = ConcurrentHashMap<String, MutableStateFlow<PlanSnapshot>>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        appContext = context.applicationContext
        load()
        loaded = true
    }

    private fun storeFile(): File? {
        val ctx = appContext ?: return null
        val dir = File(ctx.filesDir, DIR)
        if (!dir.exists() && !dir.mkdirs()) return null
        return File(dir, FILE)
    }

    private fun load() {
        val file = storeFile() ?: return
        if (!file.isFile) return
        runCatching {
            val stored: Map<String, PlanSnapshot> = json.decodeFromString(file.readText())
            plans.putAll(stored)
            stored.keys.forEach { key -> flowOf(key).value = plans[key] ?: PlanSnapshot() }
        }.onFailure {
            Log.w(TAG, "load failed, starting empty", it)
        }
    }

    private fun persist() {
        val file = storeFile() ?: return
        runCatching {
            // 先写临时文件再改名：写到一半被杀不会留下半截 JSON
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(HashMap(plans)))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }.onFailure {
            Log.w(TAG, "persist failed", it)
        }
    }

    private fun flowOf(conversationId: String): MutableStateFlow<PlanSnapshot> =
        flows.getOrPut(conversationId) { MutableStateFlow(plans[conversationId] ?: PlanSnapshot()) }

    fun observe(conversationId: String): StateFlow<PlanSnapshot> = flowOf(conversationId).asStateFlow()

    fun latest(conversationId: String): PlanSnapshot = plans[conversationId] ?: PlanSnapshot()

    fun set(conversationId: String, snapshot: PlanSnapshot) {
        plans[conversationId] = snapshot
        flowOf(conversationId).value = snapshot
        persist()
    }

    /** 全部完成后 3 秒自动隐藏已经走过：记到盘上，大退重进后不再冒出来闪 3 秒 */
    fun markCompletedHidden(conversationId: String) {
        val current = plans[conversationId] ?: return
        if (current.completedHidden) return
        set(conversationId, current.copy(completedHidden = true))
    }

    fun clear(conversationId: String) {
        plans.remove(conversationId)
        flowOf(conversationId).value = PlanSnapshot()
        persist()
    }
}
