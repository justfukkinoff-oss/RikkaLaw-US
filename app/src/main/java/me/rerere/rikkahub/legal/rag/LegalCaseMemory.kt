package me.rerere.rikkahub.legal.rag

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Private working notes keyed by Project AND matter, including in the shared Library. */
internal class LegalCaseMemory(private val index: LegalIndex) {
    @Serializable
    data class Source(val docId: Long, val locator: String)
    data class Summary(val projectId: String, val matter: String, val title: String, val updatedAt: Long)
    data class Note(
        val section: String, val title: String, val body: String, val revision: Int,
        val updatedAt: Long, val sources: List<Source>,
    )

    companion object {
        fun createTable(db: SupportSQLiteDatabase) = db.execSQL(
            """CREATE TABLE IF NOT EXISTS case_memory (
                project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
                matter TEXT NOT NULL, section TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL,
                sources TEXT NOT NULL, revision INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                PRIMARY KEY (project_id, matter, section)
            )""",
        )
    }

    fun list(projectId: String?, matter: String?, limit: Int, offset: Int): List<Summary> {
        val terms = listOfNotNull(projectId?.let { "project_id = ?" }, matter?.let { "matter = ?" })
        val filter = if (terms.isEmpty()) "" else "WHERE ${terms.joinToString(" AND ")}"
        val args = listOfNotNull<Any>(projectId, matter, limit, offset).toTypedArray()
        return index.db.query(
            """SELECT project_id, matter, MAX(title), MAX(updated_at) AS newest
               FROM case_memory $filter GROUP BY project_id, matter
               ORDER BY newest DESC, project_id, matter LIMIT ? OFFSET ?""", args,
        ).use { c -> buildList {
            while (c.moveToNext()) add(Summary(c.getString(0), c.getString(1), c.getString(2), c.getLong(3)))
        } }
    }

    fun read(projectId: String, matter: String, section: String? = null): List<Note> {
        val suffix = if (section == null) "" else " AND section = ?"
        val args = if (section == null) arrayOf<Any?>(projectId, matter) else arrayOf<Any?>(projectId, matter, section)
        return index.db.query(
            """SELECT section, title, body, revision, updated_at, sources FROM case_memory
               WHERE project_id = ? AND matter = ?$suffix ORDER BY section""", args,
        ).use { c -> buildList {
            while (c.moveToNext()) add(Note(
                c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getLong(4),
                Json.decodeFromString<List<Source>>(c.getString(5)),
            ))
        } }
    }

    /** Compare and save within one transaction so parallel chats do not overwrite each other. */
    fun save(projectId: String, matter: String, title: String, section: String, body: String,
             sources: List<Source>, expectedRevision: Int): Int? {
        val db = index.db
        db.beginTransaction()
        try {
            require(db.query("SELECT 1 FROM projects WHERE id = ?", arrayOf<Any?>(projectId)).use { it.moveToFirst() }) {
                "Project no longer exists."
            }
            sources.forEach { source ->
                val doc = index.getDocument(source.docId)
                require(doc != null && doc.projectId == projectId && doc.charCount > 0) {
                    "Source ${source.docId} has no readable indexed text in this Project."
                }
            }
            val current = read(projectId, matter, section).singleOrNull()?.revision ?: 0
            val next = CaseMemoryRules.nextRevision(current, expectedRevision) ?: return null
            val existingTitle = db.query(
                "SELECT title FROM case_memory WHERE project_id = ? AND matter = ? LIMIT 1",
                arrayOf<Any?>(projectId, matter),
            ).use { c -> if (c.moveToFirst()) c.getString(0) else title }
            check(db.insert("case_memory", CONFLICT_REPLACE, ContentValues().apply {
                put("project_id", projectId); put("matter", matter); put("section", section)
                put("title", existingTitle); put("body", body); put("revision", next)
                put("updated_at", System.currentTimeMillis()); put("sources", Json.encodeToString(sources))
            }) != -1L)
            db.setTransactionSuccessful()
            return next
        } finally {
            db.endTransaction()
        }
    }
}
