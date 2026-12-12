package me.rerere.rikkahub.data.db.migrations

import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.db.DatabaseMigrationTracker
import me.rerere.rikkahub.data.model.conversationPreview
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.replaceLoneSurrogates
import me.rerere.rikkahub.utils.splitSqliteMergedSurrogates

private const val TAG = "Migration_38_39"

private const val LOOKBACK_NODES = 8

/**
 * 会话表新增 preview 列（IM 模式首页的会话列表摘要），并给已有会话补上。
 *
 * 本 fork 的数据库版本线走到 38 后才合入上游 IM 模式（上游是 34→35 加的 preview），
 * 所以同样的列变更落在 38→39。
 */
val Migration_38_39 = object : Migration(38, 39) {
    override fun migrate(db: SupportSQLiteDatabase) {
        Log.i(TAG, "migrate: start migrate from 38 to 39 (conversation preview)")
        DatabaseMigrationTracker.onMigrationStart(38, 39)
        try {
            db.execSQL("ALTER TABLE `ConversationEntity` ADD COLUMN `preview` TEXT NOT NULL DEFAULT ''")

            val ids = db.query("SELECT id FROM ConversationEntity").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            var filled = 0
            ids.forEach { id ->
                val preview = runCatching { previewOf(db, id) }
                    .onFailure { Log.w(TAG, "migrate: skip conversation $id", it) }
                    .getOrNull()
                    .orEmpty()
                if (preview.isNotEmpty()) {
                    db.execSQL("UPDATE ConversationEntity SET preview = ? WHERE id = ?", arrayOf(preview, id))
                    filled++
                }
            }
            Log.i(TAG, "migrate: migrate from 38 to 39 success ($filled/${ids.size} previews)")
        } finally {
            DatabaseMigrationTracker.onMigrationEnd()
        }
    }

    private fun previewOf(db: SupportSQLiteDatabase, conversationId: String): String {
        val messages = db.query(
            "SELECT messages, select_index FROM message_node WHERE conversation_id = ? " +
                "ORDER BY node_index DESC LIMIT $LOOKBACK_NODES",
            arrayOf(conversationId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    decodeMessages(cursor.getString(0))?.getOrNull(cursor.getInt(1))?.let(::add)
                }
            }
        }
        return conversationPreview(messages.asSequence()).replaceLoneSurrogates()
    }

    private fun decodeMessages(json: String): List<UIMessage>? =
        runCatching { JsonInstant.decodeFromString<List<UIMessage>>(json) }.getOrNull()
            ?: runCatching { JsonInstant.decodeFromString<List<UIMessage>>(json.splitSqliteMergedSurrogates()) }
                .getOrNull()
}
