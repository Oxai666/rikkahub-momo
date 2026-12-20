package me.rerere.rikkahub.data.log

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 工具 / 虚拟屏 / 崩溃排查用的持久日志。
 *
 * 写入是**同步落盘**（filesDir/tool-log.txt）且保留在内存 ring buffer，这样：
 *  - 设置 → 工具日志 页面能实时看到（也能在进程重启后看到上一次会话的记录）；
 *  - App 闪退时 CrashHandler 会在进程死前把堆栈同步写进来，重开 App 后还能看到。
 */
object ToolLog {
    data class Entry(
        val timestamp: Long,
        val level: Char,
        val tag: String,
        val message: String,
    )

    private const val FILE_NAME = "tool-log.txt"
    private const val MAX_FILE_BYTES = 256 * 1024L
    private const val MAX_ENTRIES = 500
    private const val HISTORY_LINES = 500

    private val lock = Any()
    private var logFile: File? = null
    private val lineFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(context: Context) {
        synchronized(lock) {
            logFile = File(context.applicationContext.filesDir, FILE_NAME)
        }
    }

    fun d(tag: String, message: String) = log('D', tag, message)

    fun i(tag: String, message: String) = log('I', tag, message)

    fun w(tag: String, message: String) = log('W', tag, message)

    fun e(tag: String, message: String, t: Throwable? = null) {
        val text = if (t == null) message else "$message\n${t.stackTraceToString()}"
        log('E', tag, text)
    }

    private fun log(level: Char, tag: String, message: String) {
        val now = System.currentTimeMillis()
        val line = "${lineFormat.format(Date(now))} $level/$tag: $message"
        if (level != 'D') {
            Log.println(if (level == 'E') Log.ERROR else Log.INFO, "ToolLog/$tag", message)
        }
        if (level == 'D') return
        synchronized(lock) {
            val file = logFile ?: return
            runCatching {
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    val keep = file.readLines().takeLast(HISTORY_LINES)
                    file.writeText(keep.joinToString("\n", postfix = "\n"))
                }
                file.appendText("$line\n")
            }
        }
    }

    /** 从磁盘读最近日志（旧→新）；页面轮询这个即可看到历史与本次会话。 */
    fun history(limit: Int = HISTORY_LINES): List<String> = synchronized(lock) {
        runCatching {
            logFile?.takeIf { it.exists() }?.readLines()?.takeLast(limit).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun clear() {
        synchronized(lock) {
            runCatching { logFile?.writeText("") }
        }
    }
}
