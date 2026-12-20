package me.rerere.rikkahub.data.vscreen

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.log.ToolLog
import me.rerere.rikkahub.data.root.RootPreferences
import me.rerere.rikkahub.data.root.RootShell
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 建屏成功后的结果（宽高是引擎 16 对齐后的实际尺寸）。 */
internal data class CreateOutcome(
    val displayId: Int,
    val width: Int,
    val height: Int,
    val trusted: Boolean,
    val codec: String?,
    val note: String?,
)

/** 虚拟屏控制通道：Shizuku 和 root 共用「管道 + app_process helper」这套实现。 */
internal interface VscreenTransport {
    suspend fun create(
        width: Int,
        height: Int,
        dpi: Int,
        mirror: Boolean,
        fps: Int,
        bitrateKbps: Int,
    ): CreateOutcome?

    suspend fun destroy(displayId: Int)

    suspend fun touch(displayId: Int, action: Int, x: Float, y: Float): Boolean

    /** 预览手势用：不等回包、不阻塞调用线程地把触摸事件写进管道（保序）。 */
    fun touchNoWait(displayId: Int, action: Int, x: Float, y: Float): Boolean

    suspend fun key(displayId: Int, keyCode: Int, metaState: Int): Boolean

    /** 成功返回 null，失败返回中文原因。 */
    suspend fun launchApp(displayId: Int, packageName: String): String?

    suspend fun setStreamEnabled(displayId: Int, enabled: Boolean)

    suspend fun requestSyncFrame(displayId: Int)

    /** helper 进程里用 screencap 截虚拟屏，返回 PNG 字节；失败返回 null（原因见 lastError）。 */
    suspend fun screenshot(displayId: Int): ByteArray?

    suspend fun diagnose(displayId: Int): String?

    fun isAlive(): Boolean

    fun lastError(): String?

    fun close()
}

internal fun align16(value: Int): Int = ((value + 15) / 16) * 16

private fun parseOutcome(json: JSONObject, fallbackWidth: Int, fallbackHeight: Int): CreateOutcome {
    val width = json.optInt("width", align16(fallbackWidth)).takeIf { it > 0 } ?: align16(fallbackWidth)
    val height = json.optInt("height", align16(fallbackHeight)).takeIf { it > 0 } ?: align16(fallbackHeight)
    return CreateOutcome(
        displayId = json.optInt("display_id", -1),
        width = width,
        height = height,
        trusted = json.optBoolean("trusted", false),
        codec = json.optString("codec").ifBlank { null },
        note = json.optString("note").ifBlank { null },
    )
}

private fun Throwable.describe(): String {
    val parts = mutableListOf<String>()
    var current: Throwable? = this
    var guard = 0
    while (current != null && guard++ < 5) {
        val message = current.message
        parts += if (message.isNullOrBlank()) {
            current.javaClass.simpleName
        } else {
            "${current.javaClass.simpleName}: $message"
        }
        current = current.cause?.takeIf { it !== current }
    }
    return parts.joinToString(" <- ")
}

private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

private fun helperCommand(context: Context): String {
    val apkPath = context.applicationInfo.sourceDir
    return "CLASSPATH=${shellQuote(apkPath)} app_process /system/bin " +
        "me.rerere.rikkahub.data.vscreen.VscreenServerMain"
}

/**
 * 通用管道通道：拉起 VscreenServerMain 子进程，stdin 一行一条 JSON 命令，stdout 是
 * [VscreenProtocol] 定长头包帧（控制回包 + H.264 帧）。
 *
 * Shizuku 与 root 的区别只在 [launcher]：前者反射 `Shizuku.newProcess`（shell UID 2000，
 * 免 root），后者 `su -c`。
 */
internal class PipeVscreenTransport(
    context: Context,
    private val label: String,
    private val launcher: () -> Process?,
    private val onFrame: (ByteArray, Boolean, Long) -> Unit,
    private val onLost: (String) -> Unit,
) : VscreenTransport {

    private val pending = ConcurrentHashMap<Long, CompletableFuture<JSONObject>>()
    private val nextId = AtomicLong(1)
    private val writeLock = Any()
    private val stderr = StringBuilder()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var alive = false

    @Volatile
    private var closed = false

    @Volatile
    private var error: String? = null

    private companion object {
        const val TAG = "VscreenTransport"
    }

    private fun stderrTail(): String = synchronized(stderr) { stderr.toString().trim().takeLast(400) }

    private fun startProcess(): Boolean {
        error = null
        synchronized(stderr) { stderr.setLength(0) }
        val proc = runCatching { launcher() }.getOrElse { failure ->
            error = "$label helper 启动失败：${failure.describe()}"
            ToolLog.e(TAG, "$label launcher threw", failure)
            return false
        }
        if (proc == null) {
            error = "$label helper 启动失败（拿不到进程：Shizuku 未连接或 su 不可用）"
            ToolLog.w(TAG, error ?: "$label launcher returned null")
            return false
        }
        ToolLog.i(TAG, "$label helper started")
        process = proc
        alive = true
        closed = false
        Thread({
            runCatching {
                proc.errorStream?.bufferedReader()?.useLines { lines ->
                    lines.forEach { line ->
                        synchronized(stderr) {
                            if (stderr.length < 4000) stderr.appendLine(line)
                        }
                    }
                }
            }
        }, "vscreen-$label-stderr").apply {
            isDaemon = true
            start()
        }

        val thread = Thread({
            try {
                val reader = VscreenProtocol.PacketReader(proc.inputStream)
                while (true) {
                    val packet = reader.read() ?: break
                    when (packet.type) {
                        VscreenProtocol.TYPE_VIDEO -> {
                            val video = runCatching {
                                VscreenProtocol.decodeVideoPayload(packet.payload)
                            }.getOrNull() ?: continue
                            onFrame(video.data, video.isConfig, video.ptsUs)
                        }

                        VscreenProtocol.TYPE_CONTROL -> {
                            val json = runCatching {
                                JSONObject(String(packet.payload, Charsets.UTF_8))
                            }.getOrNull() ?: continue
                            pending.remove(json.optLong("id", -1L))?.complete(json)
                        }
                    }
                }
            } catch (_: Throwable) {
                // 管道断了按进程退出处理
            }
            alive = false
            val detail = stderrTail()
            val reason = "$label helper 已退出" + if (detail.isBlank()) "" else "：$detail"
            pending.values.forEach { it.complete(JSONObject().put("ok", false).put("error", reason)) }
            pending.clear()
            ToolLog.w(TAG, reason)
            if (!closed) {
                error = reason
                onLost(reason)
            }
        }, "vscreen-$label-stdout")
        thread.isDaemon = true
        thread.start()
        return true
    }

    private fun request(json: JSONObject): JSONObject? {
        val proc = process ?: return null
        if (!alive) return null
        val id = nextId.getAndIncrement()
        json.put("id", id)
        val future = CompletableFuture<JSONObject>()
        pending[id] = future
        try {
            synchronized(writeLock) {
                proc.outputStream.write((json.toString() + "\n").toByteArray(Charsets.UTF_8))
                proc.outputStream.flush()
            }
        } catch (t: Throwable) {
            pending.remove(id)
            error = "$label 写管道失败：${t.describe()}"
            onLost(error ?: "$label 写管道失败")
            return null
        }
        val reply = runCatching { future.get(8, TimeUnit.SECONDS) }.getOrNull()
        pending.remove(id)
        if (reply == null && alive) {
            val detail = stderrTail()
            error = "$label helper 无响应" + if (detail.isBlank()) "" else "：$detail"
            ToolLog.w(TAG, error ?: "$label request timeout cmd=${json.optString("cmd")}")
        }
        return reply
    }

    override suspend fun create(
        width: Int,
        height: Int,
        dpi: Int,
        mirror: Boolean,
        fps: Int,
        bitrateKbps: Int,
    ): CreateOutcome? = withContext(Dispatchers.IO) {
        if (!alive && !startProcess()) return@withContext null
        val reply = request(
            JSONObject()
                .put("cmd", "create")
                .put("width", width)
                .put("height", height)
                .put("dpi", dpi)
                .put("mirror", mirror)
                .put("fps", fps)
                .put("bitrate_kbps", bitrateKbps)
        ) ?: return@withContext null
        if (!reply.optBoolean("ok", false)) {
            error = reply.optString("error").ifBlank { "$label 创建虚拟屏失败" }
            return@withContext null
        }
        parseOutcome(reply, width, height)
    }

    override suspend fun destroy(displayId: Int) = withContext(Dispatchers.IO) {
        request(JSONObject().put("cmd", "destroy").put("display_id", displayId))
        Unit
    }

    override suspend fun touch(displayId: Int, action: Int, x: Float, y: Float): Boolean =
        withContext(Dispatchers.IO) {
            val json = JSONObject()
                .put("cmd", "touch")
                .put("display_id", displayId)
                .put("action", action)
                .put("x", x.toDouble())
                .put("y", y.toDouble())
            if (action == 2) {
                // MOVE 不等回包：拖动时每帧一个来回 RTT 会把滑动拖成卡顿；helper 按 stdin 顺序处理
                return@withContext sendNoWait(json)
            }
            val reply = request(json) ?: return@withContext false
            reply.optBoolean("ok", false)
        }

    override fun touchNoWait(displayId: Int, action: Int, x: Float, y: Float): Boolean {
        val json = JSONObject()
            .put("cmd", "touch")
            .put("display_id", displayId)
            .put("action", action)
            .put("x", x.toDouble())
            .put("y", y.toDouble())
        return sendNoWait(json)
    }

    private fun sendNoWait(json: JSONObject): Boolean {
        val proc = process ?: return false
        if (!alive) return false
        json.put("id", nextId.getAndIncrement())
        json.put("noreply", true)
        return runCatching {
            synchronized(writeLock) {
                proc.outputStream.write((json.toString() + "\n").toByteArray(Charsets.UTF_8))
                proc.outputStream.flush()
            }
            true
        }.getOrDefault(false)
    }

    override suspend fun key(displayId: Int, keyCode: Int, metaState: Int): Boolean =
        withContext(Dispatchers.IO) {
            val reply = request(
                JSONObject()
                    .put("cmd", "key")
                    .put("display_id", displayId)
                    .put("key_code", keyCode)
                    .put("meta_state", metaState)
            ) ?: return@withContext false
            reply.optBoolean("ok", false)
        }

    override suspend fun launchApp(displayId: Int, packageName: String): String? =
        withContext(Dispatchers.IO) {
            val reply = request(
                JSONObject()
                    .put("cmd", "launch")
                    .put("display_id", displayId)
                    .put("package", packageName)
            ) ?: return@withContext error ?: "$label helper 无响应"
            if (reply.optBoolean("ok", false)) null else reply.optString("error").ifBlank { "投送失败" }
        }

    override suspend fun setStreamEnabled(displayId: Int, enabled: Boolean) = withContext(Dispatchers.IO) {
        request(JSONObject().put("cmd", "stream").put("display_id", displayId).put("on", enabled))
        Unit
    }

    override suspend fun requestSyncFrame(displayId: Int) = withContext(Dispatchers.IO) {
        request(JSONObject().put("cmd", "sync").put("display_id", displayId))
        Unit
    }

    override suspend fun screenshot(displayId: Int): ByteArray? = withContext(Dispatchers.IO) {
        val reply = request(JSONObject().put("cmd", "screenshot").put("display_id", displayId))
            ?: return@withContext null
        if (!reply.optBoolean("ok", false)) {
            error = reply.optString("error").ifBlank { "$label 截图失败" }
            return@withContext null
        }
        val base64 = reply.optString("png")
        if (base64.isBlank()) {
            error = "$label 截图返回为空"
            return@withContext null
        }
        runCatching { android.util.Base64.decode(base64, android.util.Base64.DEFAULT) }
            .onFailure { error = "$label 截图解码失败：${it.message}" }
            .getOrNull()
    }

    override suspend fun diagnose(displayId: Int): String? = withContext(Dispatchers.IO) {
        request(JSONObject().put("cmd", "diag").put("display_id", displayId))?.toString()
    }

    override fun isAlive(): Boolean = alive && process != null

    override fun lastError(): String? = error

    override fun close() {
        closed = true
        alive = false
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.outputStream.write("{\"cmd\":\"quit\"}\n".toByteArray(Charsets.UTF_8)) }
            runCatching { proc.outputStream.flush() }
            runCatching { proc.outputStream.close() }
            runCatching { proc.destroy() }
        }
        pending.values.forEach { it.complete(JSONObject().put("ok", false).put("error", "已关闭")) }
        pending.clear()
    }
}

/** root：su -c 拉起 app_process（模板模式 `{command}` 也兼容）。 */
internal object RootProcessLauncher {
    fun start(context: Context): Process? {
        val command = helperCommand(context)
        val raw = RootPreferences.suCommand()
        val argv = if ("{command}" in raw) {
            listOf("/system/bin/sh", "-c", raw.replace("{command}", shellQuote(command)))
        } else {
            (RootShell.resolveCommand() ?: return null) + listOf("-c", command)
        }
        return ProcessBuilder(argv).redirectErrorStream(false).start()
    }
}

/**
 * Shizuku：反射调 `Shizuku.newProcess`（私有方法，但它在 Shizuku 库类里，不受 Android hidden
 * API 限制），以 shell UID（2000，Sui/root 模式下是 0）拉起同一个 helper。
 *
 * 不再走 bindUserService：那条路要 Shizuku 额外 fork user service 进程，实测 bind 会
 * 超时；newProcess 直接拿到 Process 的 stdin/stdout，跟 root 后端共用同一套协议。
 */
internal object ShizukuProcessLauncher {
    private val newProcessMethod by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    fun start(context: Context): Process? {
        val method = newProcessMethod ?: return null
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return null
        val command = helperCommand(context)
        return runCatching {
            method.invoke(null, arrayOf("sh", "-c", command), null, null) as? Process
        }.getOrNull()
    }
}

internal class ShizukuVscreenTransport(
    context: Context,
    onFrame: (ByteArray, Boolean, Long) -> Unit,
    onLost: (String) -> Unit,
) : VscreenTransport by PipeVscreenTransport(
    context = context,
    label = "Shizuku",
    launcher = { ShizukuProcessLauncher.start(context.applicationContext) },
    onFrame = onFrame,
    onLost = onLost,
)

internal class RootVscreenTransport(
    context: Context,
    onFrame: (ByteArray, Boolean, Long) -> Unit,
    onLost: (String) -> Unit,
) : VscreenTransport by PipeVscreenTransport(
    context = context,
    label = "root",
    launcher = { RootProcessLauncher.start(context.applicationContext) },
    onFrame = onFrame,
    onLost = onLost,
)
