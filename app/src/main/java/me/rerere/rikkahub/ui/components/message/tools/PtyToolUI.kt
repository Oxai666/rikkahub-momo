package me.rerere.rikkahub.ui.components.message.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.utils.jsonPrimitiveOrNull

/** 摘要最多显示的行数（与上游工具摘要一样用 maxLines + Ellipsis，不做硬裁） */
private const val SUMMARY_MAX_LINES = 4

/**
 * Compact chat cards for the four root PTY tools. The card is deliberately read-only: opening
 * the full terminal is a navigation action, not a second session.
 */
internal abstract class PtyToolUI(
    override val toolName: String,
    private val titleRes: Int,
) : ToolUIRenderer {
    override fun icon(context: ToolUIContext): ImageVector = HugeIcons.ComputerTerminal01

    @Composable
    override fun title(context: ToolUIContext): String =
        stringResource(titleRes)

    override fun hasSummary(context: ToolUIContext): Boolean = true

    @Composable
    override fun Summary(context: ToolUIContext) {
        val text = resultText(context)
        if (text.isBlank()) return
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
            maxLines = SUMMARY_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }

    @Composable
    override fun Preview(context: ToolUIContext, onDismissRequest: () -> Unit) {
        val navController = LocalNavController.current
        val text = resultText(context)
        Column(
            modifier = Modifier
                .fillMaxHeight(0.8f)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title(context),
                style = MaterialTheme.typography.titleMedium,
            )
            if (text.isNotBlank()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    onDismissRequest()
                    navController.navigate(Screen.RootTerminal)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.root_terminal_open))
            }
        }
    }

    @Composable
    private fun resultText(context: ToolUIContext): String {
        val output = context.content?.jsonObject ?: return ""
        val error = output["error"]?.jsonPrimitiveOrNull?.contentOrNull
        if (!error.isNullOrBlank()) {
            return "$error: ${output["message"]?.jsonPrimitiveOrNull?.contentOrNull.orEmpty()}"
        }
        val screen = output["screen"]?.jsonPrimitiveOrNull?.contentOrNull
        if (!screen.isNullOrBlank()) return screen
        val rows = output["changed_rows"]?.jsonArray
        if (rows != null) {
            return rows.joinToString("\n") { row ->
                val obj = row.jsonObject
                val number = obj["row"]?.jsonPrimitiveOrNull?.contentOrNull.orEmpty()
                val line = obj["text"]?.jsonPrimitiveOrNull?.contentOrNull.orEmpty()
                "$number: $line"
            }
        }
        val bytes = output["bytes_written"]?.jsonPrimitiveOrNull?.contentOrNull
        if (bytes != null) return "bytes_written: $bytes"
        val exit = output["exit_code"]?.jsonPrimitiveOrNull?.contentOrNull
        if (exit != null) return "exit_code: $exit"
        return ""
    }
}

internal object PtyOpenToolUI : PtyToolUI("pty_open", R.string.pty_tool_open_title)
internal object PtyWriteToolUI : PtyToolUI("pty_write", R.string.pty_tool_write_title)
internal object PtyReadToolUI : PtyToolUI("pty_read", R.string.pty_tool_read_title)
internal object PtyCloseToolUI : PtyToolUI("pty_close", R.string.pty_tool_close_title)
