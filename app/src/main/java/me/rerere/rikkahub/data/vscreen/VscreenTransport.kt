package me.rerere.rikkahub.data.vscreen

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.root.RootPreferences
import me.rerere.rikkahub.data.root.RootShell
import me.rerere.rikkahub.shizuku.IShizukuUserService
import me.rerere.rikkahub.shizuku.ShizukuManager
import org.json.JSONObject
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

/** 虚拟屏控制通道：Shizuku（AIDL）和 root（管道）两套实现共用这套接口。 */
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

    suspend fun key(displayId: Int, keyCode: Int, metaState: Int): Boolean

    /** 成功返回 null，失败返回中文原因。 */
    suspend fun launchApp(displayId: Int, packageName: String): String?

    suspend fun setStreamEnabled(displayId: Int, enabled: Boolean)

    suspend fun requestSyncFrame(displayId: Int)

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

/** Shizuku 后端：直接调 ShizukuUserService 里的 VscreenEngine，帧走 AIDL oneway 回调。 */
internal class ShizukuVscreenTransport(
    context: Context,
    private val onFrame: (ByteArray, Boolean, Long) -> Unit,
    private val onLost: (String) -> Unit,
) : VscreenTransport {

    private val appContext = context.applicationContext

    @Volatile
    private var service: IShizukuUserService? = null

    @Volatile
    private var sink: IVscreenVideoSink? = null

    @Volatile
    private var error: String? = null

    private suspend fun api(): IShizukuUserService? {
        val current = service
        if (current != null && runCatching { current.asBinder().isBinderAlive }.getOrDefault(false)) {
            return current
        }
        val (bound, reason) = ShizukuManager.serviceOrError(appContext)
        if (bound == null) {
            error = reason
            onLost(reason ?: "Shizuku 未连接")
            return null
        }
        service = bound
        return bound
    }

    override suspend fun create(
        width: Int,
        height: Int,
        dpi: Int,
        mirror: Boolean,
        fps: Int,
        bitrateKbps: Int,
    ): CreateOutcome? = withContext(Dispatchers.IO) {
        val api = api() ?: return@withContext null
        val displayId = runCatching {
            api.vscreenCreate(width, height, dpi, mirror, fps, bitrateKbps)
        }.getOrElse { failure ->
            error = "Shizuku 建屏调用失败：${failure.message}"
            return@withContext null
        }
        if (displayId <= 0) {
            error = "Shizuku 建屏失败（displayId=$displayId）；可能是这台机器不允许 shell 建虚拟屏"
            return@withContext null
        }
        val diag = runCatching { api.vscreenDiagnose(displayId) }.getOrNull()
        val parsed = diag?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (parsed != null && parsed.optBoolean("ok", false)) {
            parseOutcome(parsed, width, height)
        } else {
            CreateOutcome(
                displayId = displayId,
                width = align16(width),
                height = align16(height),
                trusted = false,
                codec = null,
                note = null,
            )
        }
    }

    override suspend fun destroy(displayId: Int) {
        val api = service ?: return
        runCatching { api.vscreenSetVideoSink(displayId, null) }
        runCatching { api.vscreenDestroy(displayId) }
    }

    override suspend fun touch(displayId: Int, action: Int, x: Float, y: Float): Boolean =
        withContext(Dispatchers.IO) {
            val api = api() ?: return@withContext false
            runCatching { api.vscreenTouch(displayId, action, x, y) }.getOrDefault(false)
        }

    override suspend fun key(displayId: Int, keyCode: Int, metaState: Int): Boolean =
        withContext(Dispatchers.IO) {
            val api = api() ?: return@withContext false
            runCatching { api.vscreenKey(displayId, keyCode, metaState) }.getOrDefault(false)
        }

    override suspend fun launchApp(displayId: Int, packageName: String): String? =
        withContext(Dispatchers.IO) {
            val api = api() ?: return@withContext "Shizuku 未连接"
            val ok = runCatching { api.vscreenLaunchApp(displayId, packageName) }.getOrDefault(false)
            if (ok) {
                null
            } else {
                runCatching { JSONObject(api.vscreenDiagnose(displayId)) }.getOrNull()
                    ?.optString("error")?.ifBlank { null } ?: "投送失败"
            }
        }

    override suspend fun setStreamEnabled(displayId: Int, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        val api = api() ?: return@withContext
        if (!enabled) {
            runCatching { api.vscreenSetVideoSink(displayId, null) }
            return@withContext
        }
        val current = sink ?: object : IVscreenVideoSink.Stub() {
            override fun onVideoFrame(data: ByteArray?, isConfig: Boolean, ptsUs: Long) {
                if (data != null) onFrame(data, isConfig, ptsUs)
            }
        }.also { sink = it }
        runCatching { api.vscreenSetVideoSink(displayId, current) }
        Unit
    }

    override suspend fun requestSyncFrame(displayId: Int): Unit = withContext(Dispatchers.IO) {
        val api = service ?: return@withContext
        runCatching { api.vscreenRequestSyncFrame(displayId) }
        Unit
    }

    override suspend fun diagnose(displayId: Int): String? = withContext(Dispatchers.IO) {
        val api = service ?: return@withContext null
        runCatching { api.vscreenDiagnose(displayId) }.getOrNull()
    }

    override fun isAlive(): Boolean {
        val current = service ?: return false
        return runCatching { current.asBinder().isBinderAlive }.getOrDefault(false)
    }

    override fun lastError(): String? = error

    override fun close() {
        sink = null
        service = null
    }
}

/** root 后端：su 起 app_process 的 VscreenServerMain，stdin JSON 命令 / stdout 帧协议。 */
internal class RootVscreenTransport(
    context: Context,
    private val onFrame: (ByteArray, Boolean, Long) -> Unit,
    private val onLost: (String) -> Unit,
) : VscreenTransport {

    private val appContext = context.applicationContext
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

    private fun stderrTail(): String = synchronized(stderr) { stderr.toString().trim().takeLast(300) }

    private fun startProcess(): Boolean {
        error = null
        stderr.setLength(0)
        val apkPath = appContext.applicationInfo.sourceDir
        val command = "CLASSPATH=${shellQuote(apkPath)} app_process /system/bin " +
            "me.rerere.rikkahub.data.vscreen.VscreenServerMain"
        val argv = buildRootArgv(command)
        if (argv == null) {
            error = "找不到可用的 su（root 不可用）"
            return false
        }
        val proc = runCatching {
            ProcessBuilder(argv).redirectErrorStream(false).start()
        }.getOrElse { failure ->
            error = "启动 root helper 失败：${failure.message}"
            return false
        }
        process = proc
        alive = true
        closed = false
        Thread({
            runCatching {
                proc.errorStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(stderr) {
                            if (stderr.length < 4000) stderr.appendLine(line)
                        }
                    }
                }
            }
        }, "vscreen-root-stderr").apply {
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
            val reason = "虚拟屏 helper 已退出：${stderrTail()}"
            pending.values.forEach { it.complete(JSONObject().put("ok", false).put("error", reason)) }
            pending.clear()
            if (!closed) {
                error = reason
                onLost(reason)
            }
        }, "vscreen-root-stdout")
        thread.isDaemon = true
        thread.start()
        return true
    }

    private fun buildRootArgv(command: String): List<String>? {
        val raw = RootPreferences.suCommand()
        if ("{command}" in raw) {
            return listOf("/system/bin/sh", "-c", raw.replace("{command}", shellQuote(command)))
        }
        val argv = RootShell.resolveCommand() ?: return null
        return argv + listOf("-c", command)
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
            error = "写管道失败：${t.message}"
            onLost(error ?: "写管道失败")
            return null
        }
        val reply = runCatching { future.get(8, TimeUnit.SECONDS) }.getOrNull()
        pending.remove(id)
        if (reply == null) error = "root helper 无响应"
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
            error = reply.optString("error").ifBlank { "创建虚拟屏失败" }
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
            val reply = request(
                JSONObject()
                    .put("cmd", "touch")
                    .put("display_id", displayId)
                    .put("action", action)
                    .put("x", x.toDouble())
                    .put("y", y.toDouble())
            ) ?: return@withContext false
            reply.optBoolean("ok", false)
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
            ) ?: return@withContext error ?: "root helper 无响应"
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

    override suspend fun diagnose(displayId: Int): String? = withContext(Dispatchers.IO) {
        request(JSONObject().put("cmd", "diag").put("display_id", displayId))?.toString()
    }

    override fun isAlive(): Boolean = alive && process?.isAlive == true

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

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
