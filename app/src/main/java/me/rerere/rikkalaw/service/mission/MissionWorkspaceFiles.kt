package me.rerere.rikkalaw.service.mission

import java.io.File

/**
 * Batch F - Resolve the workspace id into the real directory of the FILES area for round snapshot copying.
 *
 * Extract a separate outlet instead of plugging `WorkspaceRepository` directly in: launcher only needs "one directory", not the entire
 * Warehouse; there is no need to construct a warehouse for testing (just give it a temporary directory).
 *
 * Implementation convention: Return null when the workspace does not exist, and do not throw an exception.
 */
fun interface MissionWorkspaceFiles {

    /** Workspace FILES area root directory; if the workspace does not exist, return null. */
    suspend fun filesDir(workspaceId: String): File?
}
