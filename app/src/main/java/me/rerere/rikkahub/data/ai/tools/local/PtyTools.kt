package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.http.optInt
import me.rerere.common.http.optString
import me.rerere.rikkahub.data.pty.RootPtySessionRegistry

/**
 * Root PTY tools. Both opening a session and writing input into it ask for approval every
 * call; pty_read / pty_close remain unapproved (read the screen / close the session).
 */
fun ptyTools(registry: RootPtySessionRegistry): List<Tool> = listOf(
    ptyOpenTool(registry),
    ptyWriteTool(registry),
    ptyReadTool(registry),
    ptyCloseTool(registry),
)

private fun ptyOpenTool(registry: RootPtySessionRegistry): Tool = Tool(
    name = "pty_open",
    needsApproval = { true },
    description = "Open a persistent interactive root shell over a real PTY. The shell survives across chat turns. Multiple root PTYs may be open. Use pty_write to type, pty_read to see the screen, pty_close when finished.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("kind", buildJsonObject {
                    put("type", "string")
                    put("description", "Session kind. Only \"root\" is supported in this build.")
                    put("enum", buildJsonArray { add("root") })
                })
                put("cols", buildJsonObject {
                    put("type", "integer")
                    put("description", "Terminal columns, 20..300. Default 80.")
                })
                put("rows", buildJsonObject {
                    put("type", "integer")
                    put("description", "Terminal rows, 5..100. Default 24.")
                })
                put("cwd", buildJsonObject {
                    put("type", "string")
                    put("description", "Initial working directory. Default /.")
                })
            },
            required = emptyList(),
        )
    },
    execute = { input ->
        try {
            val result = registry.open(
                kind = input.jsonObject.optString("kind") ?: "root",
                cols = input.jsonObject.optInt("cols") ?: 80,
                rows = input.jsonObject.optInt("rows") ?: 24,
                cwd = input.jsonObject.optString("cwd"),
            )
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
                put("session_id", result.info.id)
                put("kind", result.info.kind)
                put("prompt_seen", result.promptSeen)
                put("running", result.info.running)
                put("screen", result.screen)
            }.toString()))
        } catch (error: RootPtySessionRegistry.PtyException) {
            listOf(ptError(error.code, error.message))
        } catch (error: Throwable) {
            listOf(ptError("pty_internal", error.message ?: error.javaClass.simpleName))
        }
    },
)

private fun ptyWriteTool(registry: RootPtySessionRegistry): Tool = Tool(
    name = "pty_write",
    needsApproval = { true },
    description = "Type text or send special keys to an existing root PTY. Pass either data or keys. data is limited to 2 KB per call. Each write requires user approval; hardline command patterns are still rejected.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("session_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Session id from pty_open.")
                })
                put("data", buildJsonObject {
                    put("type", "string")
                    put("description", "Literal text to type, including newline if needed.")
                })
                put("keys", buildJsonObject {
                    put("type", "array")
                    put(
                        "description",
                        "Special keys: ENTER, TAB, ESC, UP, DOWN, LEFT, RIGHT, HOME, END, PGUP, PGDN, BS, DEL, CTRL_C, CTRL_D, CTRL_L, SPACE."
                    )
                    put("items", buildJsonObject { put("type", "string") })
                })
            },
            required = listOf("session_id"),
        )
    },
    execute = { input ->
        try {
            val sessionId = input.jsonObject.optString("session_id")
                ?: return@Tool listOf(ptError("pty_no_session", "session_id is required"))
            val keys = input.jsonObject["keys"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.content }
            val result = registry.write(
                id = sessionId,
                data = input.jsonObject.optString("data"),
                keys = keys,
            )
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
                put("bytes_written", result.bytesWritten)
            }.toString()))
        } catch (error: RootPtySessionRegistry.PtyException) {
            listOf(ptError(error.code, error.message))
        } catch (error: Throwable) {
            listOf(ptError("pty_internal", error.message ?: error.javaClass.simpleName))
        }
    },
)

private fun ptyReadTool(registry: RootPtySessionRegistry): Tool = Tool(
    name = "pty_read",
    description = "Read the visible screen of a root PTY. mode=diff returns only changed rows since the previous read; mode=full returns the whole visible screen. wait_ms can wait up to 5000 ms for a change.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("session_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Session id from pty_open.")
                })
                put("mode", buildJsonObject {
                    put("type", "string")
                    put("description", "diff (default) or full.")
                    put("enum", buildJsonArray {
                        add("diff")
                        add("full")
                    })
                })
                put("wait_ms", buildJsonObject {
                    put("type", "integer")
                    put("description", "Wait for screen change, 0..5000 ms. Default 0.")
                })
            },
            required = listOf("session_id"),
        )
    },
    execute = { input ->
        try {
            val sessionId = input.jsonObject.optString("session_id")
                ?: return@Tool listOf(ptError("pty_no_session", "session_id is required"))
            val result = registry.read(
                id = sessionId,
                mode = input.jsonObject.optString("mode") ?: "diff",
                waitMs = (input.jsonObject.optInt("wait_ms") ?: 0).toLong(),
            )
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
                put("session_id", result.info.id)
                put("holder", result.info.holder)
                put("running", result.info.running)
                put("cursor", buildJsonObject {
                    put("row", result.cursorRow)
                    put("col", result.cursorCol)
                })
                put("changed_rows", buildJsonArray {
                    result.changedRows.forEach { row ->
                        add(buildJsonObject {
                            put("row", row.row)
                            put("text", row.text)
                        })
                    }
                })
                put("truncated", result.truncated)
            }.toString()))
        } catch (error: RootPtySessionRegistry.PtyException) {
            listOf(ptError(error.code, error.message))
        } catch (error: Throwable) {
            listOf(ptError("pty_internal", error.message ?: error.javaClass.simpleName))
        }
    },
)

private fun ptyCloseTool(registry: RootPtySessionRegistry): Tool = Tool(
    name = "pty_close",
    description = "Close a root PTY session. This kills the shell and its child process group.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("session_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Session id from pty_open.")
                })
            },
            required = listOf("session_id"),
        )
    },
    execute = { input ->
        try {
            val sessionId = input.jsonObject.optString("session_id")
                ?: return@Tool listOf(ptError("pty_no_session", "session_id is required"))
            val result = registry.close(sessionId)
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", result.closed)
                put("closed", result.closed)
                put("exit_code", result.exitCode)
            }.toString()))
        } catch (error: RootPtySessionRegistry.PtyException) {
            listOf(ptError(error.code, error.message))
        } catch (error: Throwable) {
            listOf(ptError("pty_internal", error.message ?: error.javaClass.simpleName))
        }
    },
)

private fun ptError(code: String, message: String): UIMessagePart.Text =
    UIMessagePart.Text(buildJsonObject {
        put("success", false)
        put("error", code)
        put("message", message)
    }.toString())
