package me.rerere.rikkahub.data.vscreen;

// 虚拟屏视频帧回调（跑在 Shizuku user service 的编码线程 → App 进程）。
// 一个 H.264 编码包一次回调：isConfig=true 时 data 是 SPS/PPS 之类的 codec config。
interface IVscreenVideoSink {
    oneway void onVideoFrame(in byte[] data, boolean isConfig, long ptsUs);
}
