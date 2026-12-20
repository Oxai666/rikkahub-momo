package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolApprovalGateTest {

    @Test
    fun `central ALWAYS_ASK gates tools that do not declare needsApproval themselves`() {
        // web_fetch / read_file / clipboard_tool 的自身 lambda 是 false，但中央表要求审批
        assertTrue(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "web_fetch",
                baseRequired = false,
                alwaysRequiresUser = false,
                yoloEnabled = false,
                headlessAutoApprove = false,
                alwaysAllowGrants = emptySet(),
            )
        )
        assertTrue(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "clipboard_tool",
                baseRequired = false,
                alwaysRequiresUser = false,
                yoloEnabled = false,
                headlessAutoApprove = false,
                alwaysAllowGrants = emptySet(),
            )
        )
        // 不在表里、自身也不要求 → 不审批
        assertFalse(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "get_time_info",
                baseRequired = false,
                alwaysRequiresUser = false,
                yoloEnabled = false,
                headlessAutoApprove = false,
                alwaysAllowGrants = emptySet(),
            )
        )
    }

    @Test
    fun `headless never auto approves NO_ALWAYS_ALLOW tools`() {
        for (tool in listOf("pty_write", "termux_session_send", "root_shell", "browser_eval_js")) {
            assertTrue(
                "headless $tool must stay Pending",
                ToolApprovalDefaults.decideNeedsApproval(
                    toolName = tool,
                    baseRequired = true,
                    alwaysRequiresUser = false,
                    yoloEnabled = false,
                    headlessAutoApprove = true,
                    alwaysAllowGrants = emptySet(),
                ),
            )
            // 即使 YOLO 打开，headless 里 NO_ALWAYS_ALLOW 也不能静默执行
            assertTrue(
                "headless+yolo $tool must stay Pending",
                ToolApprovalDefaults.decideNeedsApproval(
                    toolName = tool,
                    baseRequired = true,
                    alwaysRequiresUser = false,
                    yoloEnabled = true,
                    headlessAutoApprove = true,
                    alwaysAllowGrants = emptySet(),
                ),
            )
        }
    }

    @Test
    fun `headless auto approves ordinary approval tools`() {
        assertFalse(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "web_fetch",
                baseRequired = true,
                alwaysRequiresUser = false,
                yoloEnabled = false,
                headlessAutoApprove = true,
                alwaysAllowGrants = emptySet(),
            )
        )
    }

    @Test
    fun `persistent grant works for normal tools but not NO_ALWAYS_ALLOW`() {
        assertFalse(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "web_fetch",
                baseRequired = true,
                alwaysRequiresUser = false,
                yoloEnabled = false,
                headlessAutoApprove = false,
                alwaysAllowGrants = setOf("web_fetch"),
            )
        )
        assertTrue(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "pty_write",
                baseRequired = true,
                alwaysRequiresUser = false,
                yoloEnabled = false,
                headlessAutoApprove = false,
                alwaysAllowGrants = setOf("pty_write"),
            )
        )
    }

    @Test
    fun `ask_user always requires approval and yolo still bypasses interactive gating`() {
        assertTrue(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "ask_user",
                baseRequired = true,
                alwaysRequiresUser = true,
                yoloEnabled = true,
                headlessAutoApprove = false,
                alwaysAllowGrants = setOf("ask_user"),
            )
        )
        assertFalse(
            ToolApprovalDefaults.decideNeedsApproval(
                toolName = "root_shell",
                baseRequired = true,
                alwaysRequiresUser = false,
                yoloEnabled = true,
                headlessAutoApprove = false,
                alwaysAllowGrants = emptySet(),
            )
        )
    }

    @Test
    fun `pty_write and termux_session_send are no-always-allow entries`() {
        assertFalse(ToolApprovalDefaults.allowsAlwaysAllow("pty_write"))
        assertFalse(ToolApprovalDefaults.allowsAlwaysAllow("termux_session_send"))
        assertTrue(ToolApprovalDefaults.allowsAlwaysAllow("termux_session_start"))
    }
}
