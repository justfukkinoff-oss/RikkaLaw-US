package me.rerere.rikkalaw.data.model

import java.time.Instant
import kotlin.uuid.Uuid

/**
 * Session folders (grouped within assistants).
 */
data class Folder(
    val id: Uuid = Uuid.random(),
    val assistantId: Uuid,
    val name: String,
    val sortIndex: Int = 0,
    val createAt: Instant = Instant.now(),
)
