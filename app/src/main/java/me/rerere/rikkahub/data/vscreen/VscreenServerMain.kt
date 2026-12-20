package me.rerere.rikkahub.data.vscreen

import android.os.Looper
import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream

/**
 * root 后端的 helper 入口（由 `su -c` 以 app_process 拉起）：
 *
 * ```
 * CLASSPATH=<apk> app_process /system/bin me.rerere.rikkahub.data.vscreen.VscreenServerMain
 * ```
 *
 * 和 App 之间只有一对管道：
 *  - App → helper：stdin 一行一个 JSON 命令（create/destroy/touch/key/launch/stream/sync/diag/quit）
 *  - helper → App：stdout 定长头包帧（见 [VscreenProtocol]），type=1 控制回包，type=2 H.264 帧
 *
 * 不监听任何端口、不 nohup 后台：App 进程一死 stdin EOF，helper 自己销毁虚拟屏退出。
 */
@Keep
object VscreenServerMain {

    private val writeLock = Any()

    @JvmStatic
    fun main(args: Array<String>) {
        runCatching {
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
        }
        val out: OutputStream = BufferedOutputStream(System.out, 64 * 1024)
        VscreenEngine.setVideoSink { data, isConfig, ptsUs ->
            writeVideo(out, data, isConfig, ptsUs)
        }
        VscreenEngine.setSinkEnabled(false)

        val reader = Thread({
            BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8)).use { input ->
                while (true) {
                    val line = input.readLine() ?: break
                    val request = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    val command = request.optString("cmd")
                    val noReply = request.optBoolean("noreply", false)
                    if (noReply) {
                        runCatching { handle(request) }
                    } else {
                        val reply = runCatching { handle(request) }.getOrElse {
                            JSONObject().put("ok", false).put("error", describeError(it))
                        }
                        if (!reply.has("cmd")) reply.put("cmd", command)
                        reply.put("id", request.optLong("id", -1L))
                        writeControl(out, reply.toString())
                    }
                    if (command == "quit") break
                }
            }
            VscreenEngine.destroy(null)
            Runtime.getRuntime().halt(0)
        }, "vscreen-server-stdin")
        reader.isDaemon = false
        reader.start()

        runCatching { Looper.loop() }
        // Looper 意外退出：确保进程不挂在这里
        VscreenEngine.destroy(null)
    }

    private fun handle(request: JSONObject): JSONObject {
        return when (request.optString("cmd")) {
            "create" -> {
                val result = VscreenEngine.create(
                    width = request.optInt("width", 1080),
                    height = request.optInt("height", 1920),
                    dpi = request.optInt("dpi", 320),
                    mirror = request.optBoolean("mirror", false),
                    fps = request.optInt("fps", VscreenDefaults.DEFAULT_FPS),
                    bitrateKbps = request.optInt("bitrate_kbps", VscreenDefaults.DEFAULT_BITRATE_KBPS),
                )
                if (result == null) {
                    JSONObject().put("ok", false).put("error", VscreenEngine.lastError() ?: "创建虚拟屏失败")
                } else {
                    JSONObject()
                        .put("ok", true)
                        .put("display_id", result.displayId)
                        .put("width", result.width)
                        .put("height", result.height)
                        .put("trusted", result.trusted)
                        .put("codec", result.codecName ?: "")
                        .put("note", result.note ?: "")
                }
            }

            "destroy" -> {
                VscreenEngine.destroy(request.optInt("display_id", -1))
                JSONObject().put("ok", true)
            }

            "touch" -> {
                val ok = VscreenEngine.touch(
                    displayId = request.optInt("display_id", -1),
                    action = request.optInt("action", 0),
                    x = request.optDouble("x", 0.0).toFloat(),
                    y = request.optDouble("y", 0.0).toFloat(),
                )
                JSONObject().put("ok", ok)
            }

            "key" -> {
                val ok = VscreenEngine.key(
                    displayId = request.optInt("display_id", -1),
                    keyCode = request.optInt("key_code", 0),
                    metaState = request.optInt("meta_state", 0),
                )
                JSONObject().put("ok", ok)
            }

            "launch" -> {
                val error = VscreenEngine.launchApp(
                    displayId = request.optInt("display_id", -1),
                    packageName = request.optString("package"),
                )
                JSONObject().put("ok", error == null).apply { if (error != null) put("error", error) }
            }

            "screenshot" -> {
                val png = VscreenEngine.capturePng(request.optInt("display_id", -1))
                if (png == null) {
                    JSONObject().put("ok", false).put("error", VscreenEngine.lastError() ?: "截图失败")
                } else {
                    JSONObject()
                        .put("ok", true)
                        .put("png", android.util.Base64.encodeToString(png, android.util.Base64.NO_WRAP))
                }
            }

            "stream" -> {
                val on = request.optBoolean("on", true)
                VscreenEngine.setSinkEnabled(on)
                JSONObject().put("ok", true).put("stream", on)
            }

            "sync" -> {
                VscreenEngine.requestSyncFrame(request.optInt("display_id", -1))
                JSONObject().put("ok", true)
            }

            "diag" -> JSONObject(VscreenEngine.diagnose(request.optInt("display_id", -1)))

            "quit" -> {
                VscreenEngine.destroy(null)
                JSONObject().put("ok", true)
            }

            else -> JSONObject().put("ok", false).put("error", "unknown command")
        }
    }

    private fun describeError(t: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = t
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

    private fun writeControl(out: OutputStream, json: String) {
        synchronized(writeLock) {
            runCatching { VscreenProtocol.writeControl(out, json) }
        }
    }

    private fun writeVideo(out: OutputStream, data: ByteArray, isConfig: Boolean, ptsUs: Long) {
        synchronized(writeLock) {
            runCatching { VscreenProtocol.writeVideo(out, data, isConfig, ptsUs) }
        }
    }
}
