package me.rerere.workspace

data class Workspace(
    val id: String,
    val name: String,
    val root: String,
    val shellStatus: WorkspaceShellStatus = WorkspaceShellStatus.DISABLED,
    val createdAt: Long,
    val updatedAt: Long,
    val lastAccessAt: Long? = null,
)

enum class WorkspaceShellStatus {
    DISABLED,
    INSTALLING,
    READY,
    BROKEN,
}

enum class WorkspaceStorageArea {
    FILES,
    LINUX,
}

enum class RootfsInstallStage {
    DOWNLOADING,
    EXTRACTING,
    INSTALLED,
}

data class RootfsInstallProgress(
    val stage: RootfsInstallStage,
    val bytesRead: Long = 0,
    val totalBytes: Long? = null,
    val entriesExtracted: Int = 0,
    val currentEntry: String? = null,
)

data class WorkspaceConfig(
    val maxReadBytes: Long = 512 * 1024,
    val maxWriteBytes: Long = 2 * 1024 * 1024,
    val maxImportBytes: Long = 256L * 1024 * 1024,
    val maxListEntries: Int = 500,
    val maxSearchResults: Int = 100,
)

data class WorkspaceFileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val updatedAt: Long,
)

data class WorkspaceSearchMatch(
    val path: String,
    val line: Int,
    val text: String,
)

/** An entry in a recursive directory tree, [depth] relative to the starting directory of the tree, direct children 1 */
data class WorkspaceTreeEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val depth: Int,
)

data class WorkspaceTreeResult(
    val entries: List<WorkspaceTreeEntry>,
    val truncated: Boolean,
)

data class WorkspaceCommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false,
    val truncated: Boolean = false,
    /**
     * The command ** did not run ** (Rootfs was not installed, proot/loader was missing...), instead of returning non-0 after running.
     *
     * The difference between the two is decisive for the upper level: hook and machine acceptance regard "exit != 0" as unqualified work.
     * Dismiss "infrastructure failure" as "unconcluded". In the past, this type of failure was only reflected in `exitCode = 127`
     * and stderr, the upper layer cannot tell the difference, so every acceptance in the workspace without Rootfs is judged to be failed.
     */
    val infraFailure: Boolean = false,
)
