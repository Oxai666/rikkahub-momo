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
 * 计划是「当前这一轮任务的进度检查表」，不是长期数据：一轮生成结束（ChatService.runTurn
 * 收尾）就清掉；进程被杀留下的残留在 App 启动时用 [clearAll] 一次清空——否则重进对话
 * 会先冒出上一轮的检查表，过几秒才自己消失。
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
            file.writeText(json.encodeToString(HashMap(plans)))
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

    fun clear(conversationId: String) {
        plans.remove(conversationId)
        flowOf(conversationId).value = PlanSnapshot()
        persist()
    }

    /**
     * 清空所有会话的计划。
     *
     * App 启动时调一次：新进程里没有任何回合在跑，上一进程留下的检查表不该再显示
     * （以前会先冒出来、等 3 秒 doneShown 才消失，重进对话每次都闪一下）。
     */
    fun clearAll() {
        if (plans.isEmpty()) return
        plans.clear()
        flows.values.forEach { it.value = PlanSnapshot() }
        persist()
    }
}
