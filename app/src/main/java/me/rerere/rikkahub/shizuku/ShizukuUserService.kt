package me.rerere.rikkahub.shizuku

import me.rerere.rikkahub.data.log.AppLog
import me.rerere.rikkahub.data.vscreen.IVscreenVideoSink
import me.rerere.rikkahub.data.vscreen.VscreenEngine

/**
 * Runs under the shell UID, in the separate process Shizuku spawns for it (bound via
 * [ShizukuManager.exec] / `Shizuku.bindUserService`). `Shizuku.newProcess` is private in
 * dev.rikka.shizuku:api 13.1.5 (verified with `javap -p` against the published artifact), so
 * this AIDL user service is the supported way to run a command with Shizuku's privileges.
 *
 * The no-arg constructor is required by Shizuku's server: it instantiates this class by
 * reflection in the spawned process. Actual process launch + bounded capture + timeout
 * enforcement lives in the Android-independent [ShizukuCommandRunner] so that logic can be
 * unit-tested on the host JVM without Shizuku or a device.
 *
 * 除了跑命令（exec），虚拟屏也挂在这里：[VscreenEngine] 直接在这个 shell-UID 进程里
 * 建 VirtualDisplay + H.264 硬件编码，视频帧通过 [IVscreenVideoSink] oneway 回调推回 App。
 */
class ShizukuUserService : IShizukuUserService.Stub() {

    @Volatile
    private var videoSink: IVscreenVideoSink? = null

    init {
        AppLog.i(TAG, "constructor")
    }

    override fun exec(command: String?, timeoutMs: Int): String {
        val result = ShizukuCommandRunner.run(
            command = command.orEmpty(),
            timeoutMs = if (timeoutMs > 0) timeoutMs else DEFAULT_TIMEOUT_MS,
            maxStdoutBytes = MAX_STDOUT_BYTES,
            maxStderrBytes = MAX_STDERR_BYTES,
        )
        return result.toString()
    }

    override fun vscreenCreate(
        width: Int,
        height: Int,
        dpi: Int,
        mirror: Boolean,
        fps: Int,
        bitrateKbps: Int,
    ): Int {
        val result = VscreenEngine.create(
            width = width,
            height = height,
            dpi = dpi,
            mirror = mirror,
            fps = fps,
            bitrateKbps = bitrateKbps,
        )
        return result?.displayId ?: -1
    }

    override fun vscreenDestroy(displayId: Int) {
        VscreenEngine.destroy(if (displayId > 0) displayId else null)
    }

    override fun vscreenTouch(displayId: Int, action: Int, x: Float, y: Float): Boolean =
        VscreenEngine.touch(displayId, action, x, y)

    override fun vscreenKey(displayId: Int, keyCode: Int, metaState: Int): Boolean =
        VscreenEngine.key(displayId, keyCode, metaState)

    override fun vscreenLaunchApp(displayId: Int, packageName: String?): Boolean =
        VscreenEngine.launchApp(displayId, packageName.orEmpty()) == null

    override fun vscreenSetVideoSink(displayId: Int, sink: IVscreenVideoSink?) {
        videoSink = sink
        if (sink == null) {
            VscreenEngine.setVideoSink(null)
            return
        }
        VscreenEngine.setVideoSink { data, isConfig, ptsUs ->
            val current = videoSink
            if (current != null) {
                runCatching { current.onVideoFrame(data, isConfig, ptsUs) }
            }
        }
        VscreenEngine.setSinkEnabled(true)
    }

    override fun vscreenRequestSyncFrame(displayId: Int) {
        VscreenEngine.requestSyncFrame(displayId)
    }

    override fun vscreenDiagnose(displayId: Int): String = VscreenEngine.diagnose(displayId)

    /** Reserved method Shizuku's server calls to tear this service down. */
    override fun destroy() {
        AppLog.i(TAG, "destroy")
        runCatching { VscreenEngine.destroy(null) }
        System.exit(0)
    }

    companion object {
        private const val TAG = "ShizukuUserService"
        private const val DEFAULT_TIMEOUT_MS = 30_000
        private const val MAX_STDOUT_BYTES = 8_000
        private const val MAX_STDERR_BYTES = 2_000
    }
}
