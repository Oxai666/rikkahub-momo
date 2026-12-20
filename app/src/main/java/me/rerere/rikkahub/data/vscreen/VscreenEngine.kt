package me.rerere.rikkahub.data.vscreen

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method

/**
 * 虚拟屏核心引擎。跑在特权进程里：
 *  - Shizuku：`ShizukuUserService` 所在进程（shell UID 2000，Sui/root 模式下是 0）
 *  - root：`VscreenServerMain`（su 起的 app_process 子进程）
 *
 * 流程：伪造 `com.android.shell` Context → 用 DisplayManager 建 VirtualDisplay
 * → 输出接到 MediaCodec H.264 编码器的 inputSurface（硬件编码，帧率 30fps 可调）
 * → 编码线程把 SPS/PPS 与帧交给 sink（Shizuku 走 AIDL oneway，root 走管道）
 * → 输入注入走 InputManager 反射 + InputEvent.setDisplayId。
 *
 * 同一进程同一时刻只跑一块虚拟屏（和 momo 的 VirtualScreenManager 单实例模型一致）。
 */
private const val SHELL_PACKAGE = "com.android.shell"
private const val MIME = "video/avc"

@Keep
object VscreenEngine {

    fun interface VideoSink {
        fun onFrame(data: ByteArray, isConfig: Boolean, ptsUs: Long)
    }

    data class CreateResult(
        val displayId: Int,
        val width: Int,
        val height: Int,
        val trusted: Boolean,
        val codecName: String?,
        val note: String?,
    )

    // DisplayManager 虚拟屏 flags（AOSP DisplayManager.java 常量，编译期有些是 hidden）
    private const val FLAG_PUBLIC = 1 shl 0
    private const val FLAG_PRESENTATION = 1 shl 1
    private const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
    private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
    private const val FLAG_ROTATES_WITH_CONTENT = 1 shl 7
    private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
    private const val FLAG_TRUSTED = 1 shl 10
    private const val FLAG_OWN_DISPLAY_GROUP = 1 shl 11
    private const val FLAG_ALWAYS_UNLOCKED = 1 shl 12
    private const val FLAG_TOUCH_FEEDBACK_DISABLED = 1 shl 13
    private const val FLAG_OWN_FOCUS = 1 shl 14
    private const val FLAG_EXTRA_15 = 1 shl 15

    // Display.getFlags() 侧的标志位（校验虚拟屏是否真的拿到 TRUSTED）
    private const val DISPLAY_FLAG_TRUSTED = 1 shl 7
    private const val DISPLAY_FLAG_OWN_FOCUS = 1 shl 11

    private val lock = Any()
    private var session: Session? = null
    private var injector: InputInjector? = null

    @Volatile
    private var lastError: String? = null

    @Volatile
    private var sink: VideoSink? = null

    @Volatile
    private var sinkEnabled: Boolean = false

    fun lastError(): String? = lastError

    fun create(
        width: Int,
        height: Int,
        dpi: Int,
        mirror: Boolean,
        fps: Int,
        bitrateKbps: Int,
    ): CreateResult? = synchronized(lock) {
        session?.let { existing ->
            return CreateResult(
                displayId = existing.displayId,
                width = existing.width,
                height = existing.height,
                trusted = existing.trusted,
                codecName = existing.codecName,
                note = existing.note,
            )
        }
        lastError = null
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/view/",
                "Landroid/hardware/display/",
                "Landroid/hardware/input/",
                "Landroid/app/",
                "Landroid/os/",
            )
        }

        val alignedWidth = align16(width.coerceIn(240, 2752))
        val alignedHeight = align16(height.coerceIn(240, 4096))
        val safeDpi = dpi.coerceIn(120, 640)
        val safeFps = fps.coerceIn(1, 60)
        val bitrate = if (bitrateKbps > 0) bitrateKbps * 1000 else 4_000_000

        val context = runCatching { ShellContext.get() }.getOrElse { failure ->
            lastError = "无法伪造 shell Context：${failure.describe()}"
            return null
        }

        val encoder = runCatching { createEncoder(alignedWidth, alignedHeight, safeFps, bitrate) }
            .getOrElse { failure ->
                lastError = "H.264 编码器初始化失败：${failure.describe()}"
                return null
            }

        val displayManager = runCatching { createDisplayManager(context) }.getOrElse { failure ->
            encoder.release()
            lastError = "拿不到 DisplayManager：${failure.describe()}"
            return null
        }

        val flagsCandidates = buildFlagsCandidates(mirror)
        var virtualDisplay: VirtualDisplay? = null
        var usedFlags = 0
        var failureText: String? = null
        for (flags in flagsCandidates) {
            val created = runCatching {
                displayManager.createVirtualDisplay(
                    "RikkaHubVscreen-${System.currentTimeMillis() % 1000}",
                    alignedWidth,
                    alignedHeight,
                    safeDpi,
                    encoder.inputSurface,
                    flags,
                )
            }.getOrNull()
            val display = created?.display
            if (created != null && display != null && display.displayId > 0) {
                virtualDisplay = created
                usedFlags = flags
                break
            }
            failureText = "createVirtualDisplay 返回空（flags=0x${Integer.toHexString(flags)}）"
            runCatching { created?.release() }
        }
        if (virtualDisplay == null) {
            runCatching { encoder.release() }
            lastError = failureText ?: "createVirtualDisplay 失败"
            return null
        }

        val displayId = virtualDisplay.display.displayId
        val displayFlags = runCatching { virtualDisplay.display.flags }.getOrDefault(0)
        val trusted = (displayFlags and DISPLAY_FLAG_TRUSTED) != 0
        val hasFocus = (displayFlags and DISPLAY_FLAG_OWN_FOCUS) != 0
        applyImePolicy(displayId)
        val injector = injector ?: InputInjector().also { injector = it }
        injector.reset()

        val note = buildString {
            append("flags=0x").append(Integer.toHexString(usedFlags))
            append(" displayFlags=0x").append(Integer.toHexString(displayFlags))
            append(" trusted=").append(trusted)
            append(" ownFocus=").append(hasFocus)
        }
        val newSession = Session(
            displayId = displayId,
            virtualDisplay = virtualDisplay,
            codec = encoder.codec,
            inputSurface = encoder.inputSurface,
            width = alignedWidth,
            height = alignedHeight,
            trusted = trusted,
            codecName = encoder.codecName,
            note = note,
        )
        session = newSession
        newSession.startEncoder()
        if (sinkEnabled) newSession.requestSyncFrame()
        return CreateResult(
            displayId = displayId,
            width = alignedWidth,
            height = alignedHeight,
            trusted = trusted,
            codecName = encoder.codecName,
            note = note,
        )
    }

    fun destroy(displayId: Int? = null) = synchronized(lock) {
        val current = session ?: return@synchronized
        if (displayId != null && displayId >= 0 && current.displayId != displayId) return@synchronized
        session = null
        current.release()
        injector?.reset()
        Unit
    }

    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var gestureStartMs = 0L
    private var gestureDownOk = false
    private var gestureMoved = false

    fun touch(displayId: Int, action: Int, x: Float, y: Float): Boolean {
        val current = session ?: return false
        if (displayId >= 0 && current.displayId != displayId) return false
        val injector = injector ?: InputInjector().also { this.injector = it }
        val ok = injector.touch(current.displayId, action, x, y)
        synchronized(this) {
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    gestureDownX = x
                    gestureDownY = y
                    gestureStartMs = SystemClock.uptimeMillis()
                    gestureDownOk = ok
                    gestureMoved = false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.hypot((x - gestureDownX).toDouble(), (y - gestureDownY).toDouble()) > 12.0) {
                        gestureMoved = true
                    }
                }

                MotionEvent.ACTION_UP -> {
                    val moved = gestureMoved ||
                        kotlin.math.hypot((x - gestureDownX).toDouble(), (y - gestureDownY).toDouble()) > 12.0
                    if (!gestureDownOk || !ok) {
                        // 反射注入被拒时兜底走 input 命令（等价于 adb shell input）：
                        // 拖动过就发 swipe，否则 tap。
                        val duration = (SystemClock.uptimeMillis() - gestureStartMs).coerceIn(60L, 1500L)
                        val command = if (moved) {
                            "input -d ${current.displayId} swipe ${gestureDownX.toInt()} ${gestureDownY.toInt()} " +
                                "${x.toInt()} ${y.toInt()} $duration"
                        } else {
                            "input -d ${current.displayId} tap ${x.toInt()} ${y.toInt()}"
                        }
                        runCatching {
                            ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
                        }
                    }
                }
            }
        }
        return ok
    }

    fun key(displayId: Int, keyCode: Int, metaState: Int): Boolean {
        val current = session ?: return false
        if (displayId >= 0 && current.displayId != displayId) return false
        val injector = injector ?: InputInjector().also { this.injector = it }
        return injector.key(current.displayId, keyCode, metaState)
    }

    /** 投送应用：解析启动 Activity 后用 `am start --display`（root 与 Shizuku shell 都能跑）。 */
    fun launchApp(displayId: Int, packageName: String): String? {
        val current = session ?: return "虚拟屏没在运行"
        if (displayId >= 0 && current.displayId != displayId) return "displayId 不匹配"
        val pkg = packageName.trim()
        if (pkg.isEmpty() || !pkg.matches(Regex("[A-Za-z0-9_.]+"))) return "包名不合法"
        val component = resolveLauncherComponent(pkg) ?: return "找不到 $pkg 的启动 Activity"
        val command = "am start --display ${current.displayId} -n ${shellQuote(component)}"
        val result = runCatching { runShell(command, 20_000) }.getOrElse { return "am start 失败：${it.message}" }
        return if (result.exitCode == 0) {
            null
        } else {
            val reason = result.output.trim().ifBlank { "退出码 ${result.exitCode}" }
            "am start 失败：$reason"
        }
    }

    fun setVideoSink(sink: VideoSink?) {
        this.sink = sink
        if (sink == null) {
            sinkEnabled = false
        }
    }

    fun setSinkEnabled(enabled: Boolean) {
        sinkEnabled = enabled
        if (enabled) {
            val current = session ?: return
            current.lastConfig?.let { config ->
                runCatching { sink?.onFrame(config, true, 0L) }
            }
            current.requestSyncFrame()
        }
    }

    /** 让编码器立刻出关键帧（首帧/解码器重连/截图前用）。 */
    fun requestSyncFrame(displayId: Int = -1) {
        val current = session ?: return
        if (displayId >= 0 && current.displayId != displayId) return
        current.requestSyncFrame()
    }

    fun diagnose(displayId: Int = -1): String {
        val current = session
        return runCatching {
            val json = JSONObject()
            json.put("ok", current != null)
            current?.let {
                json.put("display_id", it.displayId)
                json.put("width", it.width)
                json.put("height", it.height)
                json.put("trusted", it.trusted)
                json.put("codec", it.codecName ?: "")
                json.put("note", it.note ?: "")
                json.put("sink_enabled", sinkEnabled && sink != null)
                json.put("last_config_bytes", it.lastConfig?.size ?: 0)
                json.put("input", injector?.status() ?: "")
                json.put("uid", Process.myUid())
                json.put("sdk", Build.VERSION.SDK_INT)
            }
            lastError?.let { json.put("error", it) }
            json.toString()
        }.getOrDefault("""{"ok":false}""")
    }

    // ---------------- 内部实现 ----------------

    private fun align16(value: Int): Int = ((value + 15) / 16) * 16

    private class EncoderHolder(
        val codec: MediaCodec,
        val inputSurface: Surface,
        val codecName: String?,
    ) {
        fun release() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { inputSurface.release() }
        }
    }

    private fun createEncoder(width: Int, height: Int, fps: Int, bitrate: Int): EncoderHolder {
        // 参数对齐 Shower 验证过的组合：只设 color-format/bitrate/frame-rate/i-frame-interval。
        // 不要加 KEY_PROFILE=Baseline（关 CABAC 画质差）、CBR、KEY_LOW_LATENCY（部分机型码控退化很糊）。
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MIME)
        val configured = runCatching {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            true
        }.getOrDefault(false)
        if (!configured) {
            runCatching { codec.release() }
            error("configure 失败")
        }
        val inputSurface = codec.createInputSurface()
        val codecName = runCatching { codec.name }.getOrNull()
        codec.start()
        return EncoderHolder(codec = codec, inputSurface = inputSurface, codecName = codecName)
    }

    private fun createDisplayManager(context: Context): DisplayManager =
        runCatching {
            val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
            ctor.isAccessible = true
            ctor.newInstance(context) as DisplayManager
        }.getOrElse {
            context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        }

    private fun buildFlagsCandidates(mirror: Boolean): List<Int> {
        val base = mutableListOf(
            FLAG_PUBLIC,
            FLAG_PRESENTATION,
            FLAG_ROTATES_WITH_CONTENT,
            FLAG_DESTROY_CONTENT_ON_REMOVAL,
            FLAG_SUPPORTS_TOUCH,
        )
        if (!mirror) base += FLAG_OWN_CONTENT_ONLY
        val trusted = base.toMutableList().apply {
            if (Build.VERSION.SDK_INT >= 33) {
                add(FLAG_TRUSTED)
                add(FLAG_OWN_DISPLAY_GROUP)
                add(FLAG_ALWAYS_UNLOCKED)
                add(FLAG_TOUCH_FEEDBACK_DISABLED)
            }
            if (Build.VERSION.SDK_INT >= 34) {
                add(FLAG_OWN_FOCUS)
                add(FLAG_EXTRA_15)
            }
        }
        val legacy = buildList {
            add(FLAG_PUBLIC)
            add(FLAG_SUPPORTS_TOUCH)
            if (!mirror) add(FLAG_OWN_CONTENT_ONLY)
        }
        return listOf(trusted.sum(), legacy.sum()).distinct()
    }

    private fun applyImePolicy(displayId: Int) {
        runCatching {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val binder = serviceManager.getDeclaredMethod("getService", String::class.java)
                .invoke(null, "window") as? android.os.IBinder ?: return@runCatching
            val windowManager = Class.forName("android.view.IWindowManager\$Stub")
                .getMethod("asInterface", android.os.IBinder::class.java)
                .invoke(null, binder) ?: return@runCatching
            if (Build.VERSION.SDK_INT >= 31) {
                val method = windowManager.javaClass.getMethod(
                    "setDisplayImePolicy",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                )
                method.invoke(windowManager, displayId, 0) // DISPLAY_IME_POLICY_LOCAL
            } else {
                val method = windowManager.javaClass.getMethod(
                    "setShouldShowIme",
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                )
                method.invoke(windowManager, displayId, true)
            }
        }
    }

    private fun resolveLauncherComponent(packageName: String): String? {
        val result = runCatching {
            runShell("cmd package resolve-activity --brief ${shellQuote(packageName)}", 15_000)
        }.getOrNull() ?: return null
        if (result.exitCode != 0) return null
        return result.output.lines()
            .map { it.trim() }
            .lastOrNull { it.contains('/') && !it.startsWith("priority=") && !it.contains(' ') }
    }

    private data class ShellResult(val exitCode: Int, val output: String)

    private fun runShell(command: String, timeoutMs: Int): ShellResult {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = Thread {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines -> lines.forEach { output.appendLine(it) } }
            }
        }.apply {
            isDaemon = true
            start()
        }
        val finished = process.waitFor(timeoutMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(500)
            return ShellResult(-1, "timeout")
        }
        reader.join(1_000)
        return ShellResult(process.exitValue(), output.toString())
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    private class Session(
        val displayId: Int,
        val virtualDisplay: VirtualDisplay,
        val codec: MediaCodec,
        val inputSurface: Surface,
        val width: Int,
        val height: Int,
        val trusted: Boolean,
        val codecName: String?,
        val note: String?,
    ) {
        @Volatile
        var running: Boolean = true

        @Volatile
        var lastConfig: ByteArray? = null

        private var encoderThread: Thread? = null

        fun startEncoder() {
            val thread = Thread({
                val info = MediaCodec.BufferInfo()
                while (running) {
                    val index = try {
                        codec.dequeueOutputBuffer(info, 10_000L)
                    } catch (_: Throwable) {
                        break
                    }
                    when {
                        index >= 0 -> {
                            try {
                                if (info.size > 0) {
                                    val buffer = codec.getOutputBuffer(index)
                                    if (buffer != null) {
                                        buffer.position(info.offset)
                                        buffer.limit(info.offset + info.size)
                                        val bytes = ByteArray(info.size)
                                        buffer.get(bytes)
                                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                                        if (isConfig) lastConfig = bytes
                                        val activeSink = VscreenEngine.sink
                                        if (VscreenEngine.sinkEnabled && activeSink != null) {
                                            runCatching { activeSink.onFrame(bytes, isConfig, info.presentationTimeUs) }
                                        }
                                    }
                                }
                            } catch (_: Throwable) {
                                // 单帧失败不影响后续编码
                            } finally {
                                runCatching { codec.releaseOutputBuffer(index, false) }
                            }
                        }
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                        else -> Unit
                    }
                }
            }, "vscreen-encoder-$displayId")
            thread.isDaemon = true
            thread.start()
            encoderThread = thread
        }

        fun requestSyncFrame() {
            runCatching {
                val params = Bundle()
                params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                codec.setParameters(params)
            }
        }

        fun release() {
            running = false
            runCatching { codec.signalEndOfInputStream() }
            encoderThread?.let { runCatching { it.join(800) } }
            runCatching { virtualDisplay.release() }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { inputSurface.release() }
        }
    }

    /** 伪造 `com.android.shell` 的 Context（参考 Maple_Code / Shower 的 app_process 做法）。 */
    private object ShellContext {
        @Volatile
        private var cached: Context? = null

        fun get(): Context = cached ?: synchronized(this) {
            cached ?: buildOnLooperThread().also { cached = it }
        }

        /**
         * `new ActivityThread()` 会创建 Handler，要求当前线程已经 prepare 过 Looper；
         * Shizuku/root helper 里调用引擎的可能是 stdin 线程（没有 Looper），
         * 所以单独起一个带 Looper 的线程来造 Context。
         */
        private fun buildOnLooperThread(): Context {
            if (Looper.myLooper() != null) {
                runCatching { if (Looper.getMainLooper() == null) Looper.prepareMainLooper() }
                return ShellContextWrapper(buildSystemContext())
            }
            var result: Context? = null
            var failure: Throwable? = null
            val thread = Thread({
                if (Looper.getMainLooper() == null) {
                    runCatching { Looper.prepareMainLooper() }
                }
                if (Looper.myLooper() == null) {
                    runCatching { Looper.prepare() }
                }
                try {
                    result = ShellContextWrapper(buildSystemContext())
                } catch (t: Throwable) {
                    failure = t
                }
            }, "vscreen-shell-context")
            thread.start()
            thread.join(6_000)
            failure?.let { throw it }
            return result ?: error("构建 shell Context 超时")
        }

        @SuppressLint("BlockedPrivateApi")
        private fun buildSystemContext(): Context {
            val activityThread = Class.forName("android.app.ActivityThread")
            var thread: Any? = runCatching {
                activityThread.getDeclaredMethod("currentActivityThread").let {
                    it.isAccessible = true
                    it.invoke(null)
                }
            }.getOrNull()
            if (thread == null) {
                val ctor = activityThread.getDeclaredConstructor()
                ctor.isAccessible = true
                thread = ctor.newInstance()
            }
            runCatching {
                activityThread.getDeclaredField("sCurrentActivityThread").let {
                    it.isAccessible = true
                    it.set(null, thread)
                }
            }
            runCatching {
                activityThread.getDeclaredField("mSystemThread").let {
                    it.isAccessible = true
                    it.setBoolean(thread!!, true)
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                runCatching {
                    val controllerClass = Class.forName("android.app.ConfigurationController")
                    val internalClass = Class.forName("android.app.ActivityThreadInternal")
                    val controller = controllerClass.getDeclaredConstructor(internalClass).let {
                        it.isAccessible = true
                        it.newInstance(thread)
                    }
                    activityThread.getDeclaredField("mConfigurationController").let {
                        it.isAccessible = true
                        it.set(thread, controller)
                    }
                }
            }
            runCatching {
                val bindClass = Class.forName("android.app.ActivityThread\$AppBindData")
                val bind = bindClass.getDeclaredConstructor().let {
                    it.isAccessible = true
                    it.newInstance()
                }
                val appInfo = android.content.pm.ApplicationInfo()
                appInfo.packageName = SHELL_PACKAGE
                bindClass.getDeclaredField("appInfo").let {
                    it.isAccessible = true
                    it.set(bind, appInfo)
                }
                activityThread.getDeclaredField("mBoundApplication").let {
                    it.isAccessible = true
                    it.set(thread, bind)
                }
            }
            val systemContext = runCatching {
                activityThread.getDeclaredMethod("getSystemContext").let {
                    it.isAccessible = true
                    it.invoke(thread) as? Context
                }
            }.getOrNull()
            if (systemContext != null) return systemContext
            val uiContext = runCatching {
                activityThread.getDeclaredMethod("getSystemUiContext").let {
                    it.isAccessible = true
                    it.invoke(thread) as? Context
                }
            }.getOrNull()
            return uiContext ?: error("ActivityThread.getSystemContext() returned null")
        }
    }

    private class ShellContextWrapper(base: Context) : ContextWrapper(base) {
        override fun getPackageName(): String = SHELL_PACKAGE

        override fun getOpPackageName(): String = SHELL_PACKAGE

        override fun getApplicationContext(): Context = this

        override fun getAttributionSource(): AttributionSource = Api31.attribution()
    }

    @RequiresApi(31)
    private object Api31 {
        fun attribution(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(SHELL_PACKAGE).build()
    }

    /** InputManager 反射注入：同时兼容 MotionEvent / KeyEvent，按 displayId 路由。 */
    // hidden API（InputEvent.setDisplayId 等）运行时用 HiddenApiBypass 豁免，lint 这里显式放行
    @SuppressLint("BlockedPrivateApi")
    private class InputInjector {
        private var inputManager: Any? = null
        private var injectMethod: Method? = null
        private var setDisplayIdMethod: Method? = null
        private var downTime: Long = 0L
        private var downDisplayId: Int = -1
        private val initErrors = mutableListOf<String>()
        private var lastDispatchError: String? = null

        init {
            if (!initFromInputManagerBinder()) {
                if (!initFromSystemService()) {
                    initFromInputManagerSingleton()
                }
            }
            setDisplayIdMethod = runCatching {
                InputEvent::class.java.getDeclaredMethod("setDisplayId", Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }
            }.recoverCatching {
                InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }
            }.onFailure { initErrors += "setDisplayId:${it.describe()}" }.getOrNull()
        }

        /** 直接拿 IInputManager binder：app_process 里没有 Application，InputManager.getInstance() 会 NPE。 */
        private fun initFromInputManagerBinder(): Boolean = runCatching {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val getService = serviceManager.getDeclaredMethod("getService", String::class.java)
                .apply { isAccessible = true }
            val binder = getService.invoke(null, "input") as? android.os.IBinder
                ?: error("ServiceManager.getService(\"input\") 返回 null")
            val stub = Class.forName("android.hardware.input.IInputManager\$Stub")
            val asInterface = stub.getMethod("asInterface", android.os.IBinder::class.java)
            val proxy = asInterface.invoke(null, binder) ?: error("IInputManager.asInterface 返回 null")
            val method = runCatching {
                proxy.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            }.recoverCatching {
                Class.forName("android.hardware.input.IInputManager")
                    .getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            }.getOrNull() ?: error("找不到 injectInputEvent")
            inputManager = proxy
            injectMethod = method
            true
        }.onFailure { initErrors += "IInputManager:${it.describe()}" }.getOrDefault(false)

        /** 用伪造的 shell Context 走 SystemServiceRegistry 拿 InputManager。 */
        private fun initFromSystemService(): Boolean = runCatching {
            val context = ShellContext.get()
            val manager =
                context.getSystemService(android.content.Context.INPUT_SERVICE) ?: error("getSystemService 返回 null")
            val method = manager.javaClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType,
            )
            inputManager = manager
            injectMethod = method
            true
        }.onFailure { initErrors += "systemService:${it.describe()}" }.getOrDefault(false)

        private fun initFromInputManagerSingleton() {
            runCatching {
                val cls = Class.forName("android.hardware.input.InputManager")
                val getInstance = cls.getDeclaredMethod("getInstance").apply { isAccessible = true }
                val manager = getInstance.invoke(null)
                inputManager = manager
                injectMethod = cls.getDeclaredMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType,
                ).apply { isAccessible = true }
            }.onFailure { initErrors += "getInstance:${it.describe()}" }
        }

        fun status(): String = buildString {
            append("manager=").append(inputManager != null)
            append(" inject=").append(injectMethod != null)
            append(" setDisplayId=").append(setDisplayIdMethod != null)
            if (initErrors.isNotEmpty()) append(" initErrors=").append(initErrors.joinToString(";"))
            lastDispatchError?.let { append(" last=").append(it) }
        }

        fun reset() {
            downTime = 0L
            downDisplayId = -1
        }

        private fun dispatch(displayId: Int, event: InputEvent): Boolean {
            val manager = inputManager ?: run {
                lastDispatchError = "no manager"
                return false
            }
            val method = injectMethod ?: run {
                lastDispatchError = "no inject method"
                return false
            }
            return runCatching {
                setDisplayIdMethod?.invoke(event, displayId)
                val ok = method.invoke(manager, event, 0) as? Boolean ?: false
                if (!ok) lastDispatchError = "inject returned false display=$displayId"
                ok
            }.getOrElse { t ->
                lastDispatchError = t.describe()
                false
            }
        }

        fun touch(displayId: Int, action: Int, x: Float, y: Float): Boolean {
            if (inputManager == null || injectMethod == null) return false
            return runCatching {
                val now = SystemClock.uptimeMillis()
                if (action == MotionEvent.ACTION_DOWN || downDisplayId != displayId) {
                    downTime = now
                    downDisplayId = displayId
                }
                val event = MotionEvent.obtain(downTime, now, action, x, y, 0)
                try {
                    event.setSource(InputDevice.SOURCE_TOUCHSCREEN)
                    dispatch(displayId, event)
                } finally {
                    event.recycle()
                }
            }.getOrDefault(false)
        }

        fun key(displayId: Int, keyCode: Int, metaState: Int): Boolean {
            if (inputManager == null || injectMethod == null) return false
            return runCatching {
                val now = SystemClock.uptimeMillis()
                val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState)
                down.setSource(InputDevice.SOURCE_KEYBOARD)
                val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState)
                up.setSource(InputDevice.SOURCE_KEYBOARD)
                val first = dispatch(displayId, down)
                val second = dispatch(displayId, up)
                first && second
            }.getOrDefault(false)
        }
    }
}

/** 虚拟屏 H.264 编码参数（App 端与引擎共享的常量）。 */
object VscreenDefaults {
    const val DEFAULT_FPS = 30
    const val DEFAULT_BITRATE_KBPS = 6000
    const val MAX_FPS = 60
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
