package me.rerere.rikkahub.shizuku;

import me.rerere.rikkahub.data.vscreen.IVscreenVideoSink;

// AIDL contract for the process Shizuku spawns under the shell UID (bound via
// Shizuku.bindUserService — Shizuku.newProcess is private in dev.rikka.shizuku:api 13.1.5,
// verified with `javap -p` against the published artifact, so this is the supported way to
// run a command with Shizuku's privileges). See ShizukuManager.kt and ShizukuUserService.kt.
interface IShizukuUserService {

    // Runs `command` under a shell, honoring `timeoutMs`, and returns a JSON object string
    // with stdout / stderr / exit_code (or a structured error on timeout / launch failure).
    // See ShizukuCommandRunner.
    String exec(String command, int timeoutMs) = 1;

    // Reserved destroy method id required by Shizuku's server contract — it calls this to
    // tear the service down.

    // ---- 虚拟屏（VscreenEngine）：Shizuku shell 身份直接建 TRUSTED 虚拟屏 + H.264 硬件编码 ----
    // 返回 displayId，失败返回 -1。mirror=true 时不带 OWN_CONTENT_ONLY（镜像主屏）。
    int vscreenCreate(int width, int height, int dpi, boolean mirror, int fps, int bitrateKbps) = 2;
    void vscreenDestroy(int displayId) = 3;
    // action: 0=DOWN 1=UP 2=MOVE，坐标是虚拟屏像素
    boolean vscreenTouch(int displayId, int action, float x, float y) = 4;
    boolean vscreenKey(int displayId, int keyCode, int metaState) = 5;
    boolean vscreenLaunchApp(int displayId, String packageName) = 6;
    // 设置视频帧 sink；传 null 表示停止推帧
    void vscreenSetVideoSink(int displayId, IVscreenVideoSink sink) = 7;
    // 让编码器立刻出一个关键帧（首帧/解码器重连/截图前用）
    void vscreenRequestSyncFrame(int displayId) = 8;
    // 诊断：JSON 字符串（displayId / flags / trusted / codec / sink 是否已挂）
    String vscreenDiagnose(int displayId) = 9;

    void destroy() = 16777114;
}
