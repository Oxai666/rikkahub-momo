package me.rerere.rikkahub.data.ai.tools

/**
 * 工具是只读还是会改状态。
 *
 * Plan 模式靠这个把工具表掐成只读子集——**必须落在工具层**，
 * 不能靠提示词说「别写文件」。模型只要有一次没听，就真写了。
 *
 * 判定方式是**白名单**：只有名字在这张表里的才算只读，
 * 其余一律按可写处理。新增工具时如果忘了登记，最坏结果是
 * Plan 模式里用不了它，不会出现「以为只读结果写坏了」。
 *
 * 登记标准只有一条：**执行完，外部世界有没有任何可观察的变化**。
 * 写文件、发消息、点屏幕、跑命令、装东西，全都算变化。
 */
object ToolAccess {

    /**
     * 只读白名单。
     *
     * 注意几个容易误判的：
     *  - `workspace_shell` 能跑任意命令 → 不算只读
     *  - `memory_write` / `clipboard_tool` 会写 → 不算只读
     *  - `take_screenshot` 会产生一张图，但不改任何外部状态 → 算只读
     *  - `ask_user` 是 Plan 模式要用的提问工具 → 算只读
     */
    private val READ_ONLY: Set<String> = setOf(
        // ── 时间/日程/系统信息读取 ──
        "get_time_info", "get_screen_time", "calendar_query",

        // ── Shizuku 只读查询 ──
        "appops_get", "settings_get",

        // ── 文件读取 ──
        "read_file", "list_files", "file_info", "find_files",

        // ── 会话与历史读取 ──
        "conversation_read", "conversation_search", "recent_chats", "history_search",

        // ── 记忆读取 ──
        "memory_read", "memory_list",

        // ── 网络读取 ──
        "search_web", "scrape_web", "web_fetch", "web_extract",

        // ── 技能/目标读取 ──
        "use_skill", "skill_list", "get_goal",

        // ── 子代理查询 ──
        "subagent_list", "subagent_get",

        // ── PTY / Termux 屏幕输出读取 ──
        "pty_read", "termux_session_read", "termux_session_list",

        // ── 工作区只读 ──
        "workspace_read_file", "workspace_list_files", "workspace_shell_output",

        // ── 浏览器只读观察（不导航、不点击、不执行 JS） ──
        "browser_current_url", "browser_screenshot", "browser_get_text", "browser_get_dom",
        "browser_get_links", "browser_wait_for", "browser_snapshot", "browser_evidence_list",
        "browser_debug_targets", "browser_hook_list", "browser_hook_hits", "browser_network_list",
        "browser_console_list", "browser_debug_status", "browser_debug_list_breakpoints",
        "browser_debug_state",

        // ── 交互与展示 ──
        "ask_user", "chart_display",
    )

    /** 这个工具执行完会不会改变外部状态。 */
    fun isReadOnly(toolName: String): Boolean = toolName in READ_ONLY

    /** 暴露出去给测试和 UI 用。 */
    fun readOnlyToolNames(): Set<String> = READ_ONLY
}
