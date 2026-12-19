package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class LocalToolOption {
    @Serializable
    @SerialName("javascript_engine")
    data object JavascriptEngine : LocalToolOption()

    @Serializable
    @SerialName("time_info")
    data object TimeInfo : LocalToolOption()

    @Serializable
    @SerialName("clipboard")
    data object Clipboard : LocalToolOption()

    @Serializable
    @SerialName("tts")
    data object Tts : LocalToolOption()

    @Serializable
    @SerialName("ask_user")
    data object AskUser : LocalToolOption()

    @Serializable
    @SerialName("screen_time")
    data object ScreenTime : LocalToolOption()

    @Serializable
    @SerialName("calendar")
    data object Calendar : LocalToolOption()

    @Serializable
    @SerialName("chart_display")
    data object ChartDisplay : LocalToolOption()

    @Serializable
    @SerialName("phone_use")
    data object PhoneUse : LocalToolOption()

    /**
     * root_shell：以 root 身份执行命令。
     *
     * 默认关着。开了之后模型能看到这个工具，能不能真跑还取决于设备有没有
     * su、以及用户有没有在授权弹窗里点同意。
     */
    @Serializable
    @SerialName("root")
    data object Root : LocalToolOption()

    /** root_pty：常驻交互式 root 终端，pty_open/write/read/close。 */
    @Serializable
    @SerialName("root_pty")
    data object RootPty : LocalToolOption()

    /**
     * 工作流已删除（改成设置页的定时任务）。这个值留着只为让旧配置里的
     * "workflows" 还能解码，装配工具时不再认它。
     */
    @Serializable
    @SerialName("workflows")
    @Deprecated("工作流功能已删除")
    data object Workflows : LocalToolOption()

    /**
     * shizuku_exec 加上一批应用管理工具。
     *
     * 走 Shizuku 拿到 shell UID（等同 `adb shell`），不需要 root。
     * 一组是通用的：exec / 强制停止 / 禁用 / 启用 / 卸载，
     * 另一组是 appops 和 settings 的读写。
     *
     * 需要装 Shizuku 应用并在设置页授权。
     */
    @Serializable
    @SerialName("shizuku")
    data object Shizuku : LocalToolOption()

    /**
     * Termux：一次性命令 + tmux 持久会话。
     *
     * 需要装 Termux、允许外部应用调用（allow-external-apps=true），
     * 并且在本应用的权限页里授予 RUN_COMMAND。
     */
    @Serializable
    @SerialName("termux")
    data object Termux : LocalToolOption()

    /**
     * 子智能体：subagent_dispatch / list / get / cancel。
     *
     * 把任务拆给独立上下文的 LLM 跑，结果只回一段摘要——
     * 适合「研究一下 X」这类会把主对话上下文撑爆的活。
     */
    @Serializable
    @SerialName("sub_agents")
    data object SubAgents : LocalToolOption()

    /**
     * history_search：压缩前的完整聊天记录存档检索。
     *
     * 每次压缩前把这次要压的消息按 Markdown 存进 App 私有目录
     * （files/compaction/<助手名>__<id8>/<会话名>__<id8>/压缩会话N <时间>.md），
     * 这个工具负责按存档序号回查，压缩摘要丢掉的细节还能找回来。
     */
    @Serializable
    @SerialName("history_search")
    data object HistorySearch : LocalToolOption()

    /**
     * web_fetch / web_extract：直接抓网页并提取正文。
     *
     * 还需要「设置 → 搜索 → 网页抓取」里的全局开关一起打开，两个都开才注册。
     */
    @Serializable
    @SerialName("web_fetch")
    data object WebFetch : LocalToolOption()

    /**
     * skill_authoring：让 AI 自己写技能、改技能、删技能。
     *
     * 会改磁盘，默认关。打开后给 skill_list / skill_create / skill_update / skill_delete
     * 四个工具。
     */
    @Serializable
    @SerialName("skill_authoring")
    data object SkillAuthoring : LocalToolOption()

    /**
     * files：文件管理器，AI 直接操作设备文件（含 SAF 的 content://）。
     *
     * 会读写磁盘，默认关。打开后给 9 个 file_* 工具。
     */
    @Serializable
    @SerialName("files")
    data object Files : LocalToolOption()

    /**
     * virtual_screen：开一块额外的虚拟显示器并截图。
     *
     * 需要 root：createVirtualDisplay 要 CAPTURE_VIDEO_OUTPUT，
     * 实际动作在 su 拉起的独立进程里。
     */
    @Serializable
    @SerialName("virtual_screen")
    data object VirtualScreen : LocalToolOption()

    /**
     * browser：内嵌浏览器，AI 可以开页面、点、输入、截图、读正文。
     *
     * 每个子工具单独开关（读工具默认开、写工具默认关）。
     */
    @Serializable
    @SerialName("browser")
    data object Browser : LocalToolOption()
}
