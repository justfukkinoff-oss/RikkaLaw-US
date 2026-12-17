package me.rerere.rikkalaw.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Session folders (grouped within assistants).
 *
 * A folder belongs to an assistant (assistant_id), and the session is associated to the folder through [ConversationEntity.folderId].
 * The Room foreign key is not used here. When deleting a folder, the Repository layer manually clears the folder_id belonging to the session.
 * Avoid accidentally deleting sessions by cascading deletion and avoid the complexity of foreign key migration.
 */
@Entity(
    tableName = "conversation_folder",
    indices = [Index(value = ["assistant_id"])]
)
data class FolderEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("assistant_id")
    val assistantId: String,
    @ColumnInfo("name")
    val name: String,
    @ColumnInfo("sort_index", defaultValue = "0")
    val sortIndex: Int = 0,
    @ColumnInfo("create_at")
    val createAt: Long,
)
