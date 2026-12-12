package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
data class ConversationEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("assistant_id", defaultValue = "0950e2dc-9bd5-4801-afa3-aa887aa36b4e")
    val assistantId: String,
    @ColumnInfo("title")
    val title: String,
    @ColumnInfo("nodes")
    val nodes: String,
    @ColumnInfo("create_at")
    val createAt: Long,
    @ColumnInfo("update_at")
    val updateAt: Long,
    @ColumnInfo("suggestions", defaultValue = "[]")
    val chatSuggestions: String,
    @ColumnInfo("is_pinned", defaultValue = "0")
    val isPinned: Boolean,
    @ColumnInfo("custom_system_prompt", defaultValue = "")
    val customSystemPrompt: String = "",
    @ColumnInfo("mode_injection_ids", defaultValue = "[]")
    val modeInjectionIds: String = "[]",
    @ColumnInfo("lorebook_ids", defaultValue = "[]")
    val lorebookIds: String = "[]",
    @ColumnInfo("workspace_cwd", defaultValue = "")
    val workspaceCwd: String = "",
    @ColumnInfo("folder_id", defaultValue = "")
    val folderId: String = "",
    @ColumnInfo("config", defaultValue = "")
    val config: String = "",
    /** 会话级工作区覆盖（Uuid 字符串）。空 = 跟随助手。 */
    @ColumnInfo("workspace_id_override", defaultValue = "")
    val workspaceIdOverride: String = "",
    /** 会话级工具白名单（JSON 数组，只减不增）。空数组 = 不裁剪。 */
    @ColumnInfo("tool_scope_override", defaultValue = "[]")
    val toolScopeOverride: String = "[]",
    // 最后一条消息的摘要，保存会话时从消息里算出来，会话列表直接读它，不用加载消息
    @ColumnInfo("preview", defaultValue = "")
    val preview: String = "",
)
