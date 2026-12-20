package me.rerere.rikkahub.data.vscreen

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.log.ToolLog
import me.rerere.rikkahub.data.root.RootShell
import me.rerere.rikkahub.shizuku.ShizukuManager
import me.rerere.rikkahub.shizuku.ShizukuStatus
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

private const val TAG = "VirtualScreen"

enum class VscreenBackend { SHIZUKU, ROOT }

/**
 * 虚拟屏幕的 App 侧控制。
 *
 * 底层有两条通道（见 [VscreenTransport]）：
 *  - Shizuku（优先，免 root）：AIDL 调 ShizukuUserService 里的 [VscreenEngine]；
 *  - root（兜底）：su 起 app_process 的 [VscreenServerMain]，走 stdin/stdout 管道。
 *
 * 画面是 H.264 硬件流：引擎编码 → 本类分发给 [FrameListener]（预览页/全屏页/悬浮小船
 * 各自的 [VscreenVideoRenderer] 解码到 TextureView Surface）。不再有 TCP 端口和 JPEG 轮询。
 */
object VirtualScreenManager {

    data class State(
        val running: Boolean = false,
        val starting: Boolean = false,
        /** 兼容字段：旧版 TCP 端口，新实现恒为 0 */
        val port: Int = 0,
        val width: Int = 0,
        val height: Int = 0,
        val mirror: Boolean = false,
        val fps: Int = 30,
        val quality: Int = 80,
        val displayId: Int = -1,
        val error: String? = null,
        val backend: VscreenBackend? = null,
        val trusted: Boolean = true,
        val note: String? = null,
    )

    data class LaunchResult(val ok: Boolean, val message: String)

    fun interface FrameListener {
        fun onVideoFrame(data: ByteArray, isConfig: Boolean, ptsUs: Long)
    }

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listeners = CopyOnWriteArrayList<FrameListener>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var transport: VscreenTransport? = null

    @Volatile
    private var activeBackend: VscreenBackend? = null

    @Volatile
    private var activeDisplayId: Int = -1

    @Volatile
    private var streamWanted: Boolean = false
    private val streamMutex = Mutex()
    private val startMutex = Mutex()

    // 帧缓存：config(SPS/PPS) + 最近一个完整 GOP（关键帧起），给新挂上的解码器回放，
    // 这样画面静止时切换大窗/展开小窗也能立刻出图（不用等下一次屏幕刷新）。
    private val frameLock = Any()
    private var cachedConfig: ByteArray? = null
    private val cachedGop = ArrayDeque<ByteArray>()
    private var cachedGopBytes = 0

    private const val MAX_GOP_FRAMES = 120
    private const val MAX_GOP_BYTES = 12 * 1024 * 1024

    private const val PREFS = "rikkahub.vscreen"
    private const val KEY_WIDTH = "width"
    private const val KEY_HEIGHT = "height"
    private const val KEY_DPI = "dpi"
    private const val KEY_MIRROR = "mirror"
    private const val KEY_FPS = "fps"
    private const val KEY_QUALITY = "quality"
    private const val KEY_BACKEND = "backend"
    private const val KEY_WAS_RUNNING = "was_running"
    private const val KEY_PACKAGE = "launched_package"
    private const val KEY_ACTIVITY = "launched_activity"

    /** 用户在设置页选的启动方式；null = 自动（Shizuku 优先、root 兜底）。 */
    fun preferredBackend(context: Context): VscreenBackend? = runCatching {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BACKEND, null)
            ?.let { value -> VscreenBackend.entries.firstOrNull { it.name == value } }
    }.getOrNull()

    fun setPreferredBackend(context: Context, backend: VscreenBackend?) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (backend == null) editor.remove(KEY_BACKEND) else editor.putString(KEY_BACKEND, backend.name)
        editor.apply()
        ToolLog.i(TAG, "preferred backend -> ${backend?.name ?: "AUTO"}")
    }

    private fun persist(context: Context, state: State, dpi: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_WAS_RUNNING, true)
            .putInt(KEY_WIDTH, state.width)
            .putInt(KEY_HEIGHT, state.height)
            .putInt(KEY_DPI, dpi)
            .putBoolean(KEY_MIRROR, state.mirror)
            .putInt(KEY_FPS, state.fps)
            .putInt(KEY_QUALITY, state.quality)
            .apply()
    }

    private fun persistLaunch(context: Context, packageName: String, activity: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PACKAGE, packageName)
            .putString(KEY_ACTIVITY, activity)
            .apply()
    }

    private fun clearPersisted(context: Context) {
        // 只清运行态参数，保留用户选的启动方式（KEY_BACKEND），否则 stop 一次后 AI 又回 AUTO
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_WAS_RUNNING)
            .remove(KEY_WIDTH)
            .remove(KEY_HEIGHT)
            .remove(KEY_DPI)
            .remove(KEY_MIRROR)
            .remove(KEY_FPS)
            .remove(KEY_QUALITY)
            .remove(KEY_PACKAGE)
            .remove(KEY_ACTIVITY)
            .apply()
    }

    private fun dispatchFrame(data: ByteArray, isConfig: Boolean, ptsUs: Long) {
        synchronized(frameLock) {
            recordFrameLocked(data, isConfig)
            listeners.forEach { listener -> runCatching { listener.onVideoFrame(data, isConfig, ptsUs) } }
        }
    }

    private fun recordFrameLocked(data: ByteArray, isConfig: Boolean) {
        if (isConfig) {
            cachedConfig = data.copyOf()
            return
        }
        val keyFrame = H264Utils.isKeyFrame(data)
        if (cachedGop.isEmpty()) {
            if (!keyFrame) return
        } else if (keyFrame) {
            cachedGop.clear()
            cachedGopBytes = 0
        }
        val size = data.size
        if (cachedGop.size >= MAX_GOP_FRAMES || cachedGopBytes + size > MAX_GOP_BYTES) {
            // 放不下就丢掉旧 GOP；P 帧不能当新 GOP 起点，等下一个关键帧
            cachedGop.clear()
            cachedGopBytes = 0
            if (!keyFrame) return
        }
        cachedGop.addLast(data)
        cachedGopBytes += size
    }

    private fun clearFrameCache() {
        synchronized(frameLock) {
            cachedConfig = null
            cachedGop.clear()
            cachedGopBytes = 0
        }
    }

    private fun handleLost(reason: String) {
        val current = _state.value
        if (!current.running) return
        Log.w(TAG, "virtual screen lost: $reason")
        ToolLog.w(TAG, "virtual screen lost: $reason")
        val oldTransport = transport
        transport = null
        activeBackend = null
        activeDisplayId = -1
        streamWanted = false
        clearFrameCache()
        _state.value = State(error = reason)
        runCatching { oldTransport?.close() }
        appContext?.let { clearPersisted(it) }
    }

    /**
     * 启动虚拟屏。Shizuku 可用就先用 Shizuku（免 root），失败再试 root。
     * width/height 是期望尺寸，引擎会按 16 对齐后写回 [State]。
     */
    suspend fun start(
        context: Context,
        width: Int = 1080,
        height: Int = 1920,
        dpi: Int = 320,
        mirror: Boolean = false,
        fps: Int = 30,
        quality: Int = 80,
        backend: VscreenBackend? = null,
    ): Boolean {
        if (_state.value.running) return true
        if (_state.value.starting) return false
        return startMutex.withLock {
            if (_state.value.running) return@withLock true
            if (_state.value.starting) return@withLock false
            startLocked(context, width, height, dpi, mirror, fps, quality, backend)
        }
    }

    private suspend fun startLocked(
        context: Context,
        width: Int,
        height: Int,
        dpi: Int,
        mirror: Boolean,
        fps: Int,
        quality: Int,
        backend: VscreenBackend?,
    ): Boolean = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        appContext = app
        _state.value =
            State(starting = true, width = width, height = height, mirror = mirror, fps = fps, quality = quality)

        val bitrateKbps = ((quality / 100f) * 10_000f).toInt().coerceIn(1500, 12_000)
        val shizukuReady = runCatching { ShizukuManager.status(app) == ShizukuStatus.READY }.getOrDefault(false)
        val rootReady = runCatching { RootShell.isAvailable() }.getOrDefault(false)
        val selected = backend ?: preferredBackend(app)
        val order = buildList {
            if (selected != null) {
                add(selected)
            } else {
                if (shizukuReady) add(VscreenBackend.SHIZUKU)
                if (rootReady) add(VscreenBackend.ROOT)
                if (isEmpty()) add(VscreenBackend.SHIZUKU)
            }
        }
        ToolLog.i(
            TAG,
            "start request ${width}x$height@${fps}fps q=$quality mirror=$mirror " +
                "selected=${selected?.name ?: "AUTO"} order=${order.joinToString { it.name }} " +
                "shizukuReady=$shizukuReady rootReady=$rootReady",
        )

        val errors = mutableListOf<String>()
        for (candidateBackend in order) {
            val candidate = createTransport(candidateBackend)
            val outcome = runCatching {
                candidate.create(
                    width = width,
                    height = height,
                    dpi = dpi,
                    mirror = mirror,
                    fps = fps.coerceIn(1, VscreenDefaults.MAX_FPS),
                    bitrateKbps = bitrateKbps,
                )
            }.getOrNull()
            if (outcome == null || outcome.displayId <= 0) {
                val reason = candidate.lastError() ?: "创建虚拟屏失败"
                errors += "${backendLabel(candidateBackend)}：$reason"
                ToolLog.w(TAG, "backend=${candidateBackend.name} create failed: $reason")
                runCatching { candidate.close() }
                continue
            }
            transport = candidate
            activeBackend = candidateBackend
            activeDisplayId = outcome.displayId
            streamWanted = false
            clearFrameCache()
            val newState = State(
                running = true,
                port = 0,
                width = outcome.width,
                height = outcome.height,
                mirror = mirror,
                fps = fps.coerceIn(1, VscreenDefaults.MAX_FPS),
                quality = quality,
                displayId = outcome.displayId,
                backend = candidateBackend,
                trusted = outcome.trusted,
                note = outcome.note,
            )
            _state.value = newState
            persist(app, newState, dpi)
            val line = "ready backend=${candidateBackend.name} display=${outcome.displayId} " +
                "${outcome.width}x${outcome.height} trusted=${outcome.trusted} " +
                "codec=${outcome.codec} note=${outcome.note}"
            Log.i(TAG, line)
            ToolLog.i(TAG, line)
            return@withContext true
        }
        val message = errors.joinToString("；").ifBlank {
            if (selected != null) "${backendLabel(selected)} 不可用（未就绪）" else "没有可用的 Shizuku 或 root"
        }
        ToolLog.w(TAG, "start failed: $message")
        _state.value = State(error = message)
        false
    }

    private fun backendLabel(backend: VscreenBackend): String = when (backend) {
        VscreenBackend.SHIZUKU -> "Shizuku"
        VscreenBackend.ROOT -> "root"
    }

    private fun createTransport(backend: VscreenBackend): VscreenTransport {
        val app = checkNotNull(appContext) { "VirtualScreenManager 还没初始化" }
        return when (backend) {
            VscreenBackend.SHIZUKU -> ShizukuVscreenTransport(app, ::dispatchFrame, ::handleLost)
            VscreenBackend.ROOT -> RootVscreenTransport(app, ::dispatchFrame, ::handleLost)
        }
    }

    suspend fun stop(context: Context? = null) = withContext(Dispatchers.IO) {
        ToolLog.i(TAG, "stop requested")
        runCatching {
            withContext(Dispatchers.Main.immediate) { VirtualScreenOverlay.hide() }
        }
        val state = _state.value
        val oldTransport = transport
        transport = null
        activeBackend = null
        activeDisplayId = -1
        streamWanted = false
        clearFrameCache()
        _state.value = State()
        if (oldTransport != null) {
            if (state.displayId >= 0) runCatching { oldTransport.destroy(state.displayId) }
            runCatching { oldTransport.close() }
        }
        val ctx = context?.applicationContext ?: appContext
        if (ctx != null) clearPersisted(ctx)
    }

    suspend fun restore(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (_state.value.running) return@withContext true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_WAS_RUNNING, false)) return@withContext false
        val width = prefs.getInt(KEY_WIDTH, 1080)
        val height = prefs.getInt(KEY_HEIGHT, 1920)
        val dpi = prefs.getInt(KEY_DPI, 320)
        val mirror = prefs.getBoolean(KEY_MIRROR, false)
        val fps = prefs.getInt(KEY_FPS, 30).coerceIn(1, 60)
        val quality = prefs.getInt(KEY_QUALITY, 80).coerceIn(10, 100)
        val ok = start(context, width, height, dpi = dpi, mirror = mirror, fps = fps, quality = quality)
        if (!ok) {
            clearPersisted(context)
            return@withContext false
        }
        relaunchLast(context)
        true
    }

    private suspend fun relaunchLast(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val packageName = prefs.getString(KEY_PACKAGE, null)?.takeIf { it.isNotBlank() } ?: return
        val activity = prefs.getString(KEY_ACTIVITY, null)
        val result = launchApp(context, packageName, activity)
        Log.i(TAG, "relaunch last app $packageName -> ${result.ok} ${result.message}")
    }

    suspend fun isProcessAlive(): Boolean = withContext(Dispatchers.IO) {
        transport?.isAlive() ?: false
    }

    // ---------------- 帧流 ----------------

    fun addFrameListener(listener: FrameListener) {
        val first: Boolean
        synchronized(frameLock) {
            if (!listeners.contains(listener)) listeners.add(listener)
            first = listeners.size == 1
            // 先把缓存的 config 和最近一个 GOP 回放给新解码器：静态画面也能立刻出图
            cachedConfig?.let { config -> runCatching { listener.onVideoFrame(config, true, 0L) } }
            cachedGop.forEach { frame -> runCatching { listener.onVideoFrame(frame, false, 0L) } }
        }
        if (first) setStreamEnabled(true) else requestSyncFrame()
    }

    fun removeFrameListener(listener: FrameListener) {
        listeners.remove(listener)
        if (listeners.isEmpty()) setStreamEnabled(false)
    }

    private fun setStreamEnabled(enabled: Boolean) {
        streamWanted = enabled
        if (transport == null || activeDisplayId < 0) return
        scope.launch {
            streamMutex.withLock {
                val currentTransport = transport ?: return@withLock
                val displayId = activeDisplayId
                if (displayId < 0) return@withLock
                runCatching { currentTransport.setStreamEnabled(displayId, streamWanted) }
            }
        }
    }

    private val touchSender = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vscreen-touch").apply { isDaemon = true }
    }

    /** 预览手势直通入口：非挂起、不阻塞主线程，单线程按序写管道。 */
    fun sendTouchNoWait(action: Int, x: Float, y: Float) {
        val current = _state.value
        if (!current.running || current.displayId < 0) return
        val currentTransport = transport ?: return
        val displayId = current.displayId
        touchSender.execute {
            runCatching { currentTransport.touchNoWait(displayId, action, x, y) }
        }
    }

    fun requestSyncFrame() {
        val displayId = activeDisplayId
        val currentTransport = transport
        if (currentTransport == null || displayId < 0) return
        scope.launch { runCatching { currentTransport.requestSyncFrame(displayId) } }
    }

    // ---------------- 输入 ----------------

    suspend fun sendTouch(action: Int, x: Float, y: Float): Boolean {
        val current = _state.value
        val currentTransport = transport ?: return false
        if (!current.running || current.displayId < 0) return false
        return currentTransport.touch(current.displayId, action, x, y)
    }

    suspend fun touchDown(x: Float, y: Float): Boolean = sendTouch(0, x, y)

    suspend fun touchMove(x: Float, y: Float): Boolean = sendTouch(2, x, y)

    suspend fun touchUp(x: Float, y: Float): Boolean = sendTouch(1, x, y)

    suspend fun key(keyCode: Int, metaState: Int = 0): Boolean {
        val current = _state.value
        val currentTransport = transport ?: return false
        if (!current.running || current.displayId < 0) return false
        return currentTransport.key(current.displayId, keyCode, metaState)
    }

    suspend fun tap(x: Float, y: Float): Boolean {
        val down = touchDown(x, y)
        if (!down) {
            ToolLog.w(TAG, "tap failed at $x,$y")
            _state.value = _state.value.copy(error = "点击注入失败")
            return false
        }
        delay(30)
        return touchUp(x, y)
    }

    suspend fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 250,
    ): Boolean {
        val steps = 12
        val stepDelay = (durationMs / steps).coerceAtLeast(8L)
        if (!touchDown(x1, y1)) {
            ToolLog.w(TAG, "swipe failed at $x1,$y1")
            _state.value = _state.value.copy(error = "滑动注入失败")
            return false
        }
        for (i in 1..steps) {
            delay(stepDelay)
            val t = i.toFloat() / steps
            touchMove(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t)
        }
        delay(stepDelay)
        return touchUp(x2, y2)
    }

    // ---------------- 其它 ----------------

    suspend fun launchApp(
        context: Context,
        packageName: String,
        activity: String? = null,
    ): LaunchResult = withContext(Dispatchers.IO) {
        val current = _state.value
        if (!current.running) return@withContext LaunchResult(false, "虚拟屏没在运行")
        if (current.displayId < 0) return@withContext LaunchResult(false, "拿不到 displayId，重建一次虚拟屏试试")
        if (current.mirror) return@withContext LaunchResult(false, "镜像模式不能投应用，先关掉「镜像当前屏幕」")
        val currentTransport = transport ?: return@withContext LaunchResult(false, "虚拟屏通道已断开")
        val pkg = packageName.trim()
        val error = currentTransport.launchApp(current.displayId, pkg)
        ToolLog.i(TAG, "launch pkg=$pkg activity=$activity -> ${error ?: "ok"}")
        if (error == null) {
            persistLaunch(context, pkg, activity)
            LaunchResult(true, pkg)
        } else {
            LaunchResult(false, error)
        }
    }

    suspend fun diagnose(): String? = withContext(Dispatchers.IO) {
        val currentTransport = transport ?: return@withContext null
        val displayId = activeDisplayId
        if (displayId < 0) return@withContext null
        currentTransport.diagnose(displayId)
    }

    suspend fun screenshot(): Bitmap? = withContext(Dispatchers.IO) {
        val current = _state.value
        if (!current.running || current.displayId < 0) {
            _state.value = _state.value.copy(error = "虚拟屏没在运行")
            return@withContext null
        }
        if (current.width <= 0 || current.height <= 0) return@withContext null
        ToolLog.i(TAG, "screenshot begin display=${current.displayId} ${current.width}x${current.height}")
        val session = runCatching { VscreenScreenshotSession(current.width, current.height) }.getOrElse { t ->
            ToolLog.e(TAG, "screenshot session init failed", t)
            _state.value = _state.value.copy(error = "截图初始化失败：${t.message ?: t.javaClass.simpleName}")
            return@withContext null
        }
        val listener = FrameListener { data, isConfig, _ -> session.submit(data, isConfig) }
        try {
            addFrameListener(listener)
            transport?.let { t -> runCatching { t.requestSyncFrame(current.displayId) } }
            val startedAt = android.os.SystemClock.uptimeMillis()
            val bitmap = session.awaitBitmap(2500)
            if (bitmap == null) {
                ToolLog.w(TAG, "screenshot timeout (no frame within 2500ms)")
                _state.value = _state.value.copy(error = "截图超时（等不到关键帧）")
            } else {
                ToolLog.i(
                    TAG,
                    "screenshot ok ${bitmap.width}x${bitmap.height} " +
                        "took=${android.os.SystemClock.uptimeMillis() - startedAt}ms",
                )
            }
            bitmap
        } catch (t: Throwable) {
            ToolLog.e(TAG, "screenshot failed", t)
            _state.value = _state.value.copy(error = "截图失败：${t.message ?: t.javaClass.simpleName}")
            null
        } finally {
            removeFrameListener(listener)
            runCatching { session.close() }
        }
    }
}
