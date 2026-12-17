package me.rerere.rikkalaw.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.db.dao.WorkspaceDAO
import me.rerere.rikkalaw.data.db.entity.WorkspaceEntity
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.workspace.BackgroundStatus
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstaller
import me.rerere.workspace.WorkspaceCommandResult
import me.rerere.workspace.WorkspaceFileEntry
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import me.rerere.workspace.WorkspaceTreeResult
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.uuid.Uuid

class WorkspaceRepository(
    private val dao: WorkspaceDAO,
    private val manager: WorkspaceManager,
    private val rootfsInstaller: RootfsInstaller,
    private val settingsStore: SettingsStore,
) {
    fun listFlow(): Flow<List<WorkspaceEntity>> = dao.listFlow()

    suspend fun checkIntegrity() = withContext(Dispatchers.IO) {
        val workspaces = dao.getAll()
        for (workspace in workspaces) {
            val dir = manager.workspaceDir(workspace.root)
            if (!dir.exists()) {
                // Do not delete records when the directory is missing (for example, the workspace file is not restored along with the database after restoring the backup),
                // Only mark it as BROKEN to keep records and bind the assistant to avoid accidentally deleting the user's workspace
                Log.w(TAG, "Workspace directory missing, marking as broken: id=${workspace.id}, root=${workspace.root}")
                if (workspace.shellStatus != WorkspaceShellStatus.BROKEN.name) {
                    updateShellState(workspace.id, WorkspaceShellStatus.BROKEN.name)
                }
                continue
            }
            val statusName = workspace.shellStatus
            if ((statusName == WorkspaceShellStatus.READY.name || statusName == WorkspaceShellStatus.INSTALLING.name)
                && !manager.hasRootfs(workspace.root)
            ) {
                Log.w(TAG, "Rootfs missing, resetting shell status: id=${workspace.id}")
                updateShellState(workspace.id, WorkspaceShellStatus.DISABLED.name)
            }
        }
    }

    suspend fun getById(id: String): WorkspaceEntity? = dao.getById(id)

    suspend fun getAll(): List<WorkspaceEntity> = withContext(Dispatchers.IO) { dao.getAll() }

    suspend fun create(name: String): WorkspaceEntity {
        val id = Uuid.random().toString()
        val now = System.currentTimeMillis()
        val finalName = name.trim().ifBlank { "Workspace" }
        require(!isNameTaken(finalName, excludeId = null)) {
            "Workspace name already exists: $finalName"
        }
        val workspace = WorkspaceEntity(
            id = id,
            name = finalName,
            root = id,
            createdAt = now,
            updatedAt = now,
            lastAccessAt = null,
        )
        manager.ensureWorkspace(workspace.root)
        dao.upsert(workspace)
        return workspace
    }

    suspend fun rename(id: String, name: String): Boolean {
        val workspace = dao.getById(id) ?: return false
        val finalName = name.trim().ifBlank { workspace.name }
        require(!isNameTaken(finalName, excludeId = id)) {
            "Workspace name already exists: $finalName"
        }
        dao.upsert(
            workspace.copy(
                name = finalName,
                updatedAt = System.currentTimeMillis(),
            )
        )
        return true
    }

    /** Whether the name is already occupied by other workspaces (exact match after trim, excluding [excludeId] itself) */
    suspend fun isNameTaken(name: String, excludeId: String?): Boolean {
        val target = name.trim()
        return dao.getAll().any { it.id != excludeId && it.name.trim() == target }
    }

    suspend fun setShellCompatibilityMode(id: String, enabled: Boolean) {
        dao.setShellCompatibilityMode(id, enabled, System.currentTimeMillis())
    }

    suspend fun setToolApproval(id: String, toolName: String, needsApproval: Boolean): Boolean {
        val workspace = dao.getById(id) ?: return false
        val overrides = workspace.toolApprovalOverrides() + (toolName to needsApproval)
        dao.upsert(
            workspace.copy(
                toolApprovals = JsonInstant.encodeToString(overrides),
                updatedAt = System.currentTimeMillis(),
            )
        )
        return true
    }

    suspend fun installRootfs(
        id: String,
        url: String,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ): Boolean {
        val workspace = dao.getById(id) ?: return false
        updateShellState(workspace, WorkspaceShellStatus.INSTALLING.name)
        try {
            // runInterruptible converts coroutine cancellation into thread interruption, interrupting the blocked download/decompression cycle in install
            runInterruptible(Dispatchers.IO) {
                rootfsInstaller.install(workspace.root, url, onProgress)
            }
            updateShellState(workspace, WorkspaceShellStatus.READY.name)
            return true
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw e
        } catch (e: InterruptedException) {
            withContext(NonCancellable) {
                restoreShellState(workspace)
            }
            throw CancellationException("Rootfs install cancelled").also { it.initCause(e) }
        } catch (e: Throwable) {
            Log.e(TAG, "installRootfs failed: workspace=${workspace.id}, root=${workspace.root}, url=$url", e)
            updateShellState(workspace, WorkspaceShellStatus.BROKEN.name)
            throw e
        }
    }

    suspend fun listFiles(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        limit: Int? = null,
    ): List<WorkspaceFileEntry> = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext emptyList()
        manager.ensureWorkspace(workspace.root)
        manager.listFiles(workspace.root, path, area, limit)
    }

    suspend fun readText(
        id: String,
        path: String,
    ): String = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.readText(workspace.root, path)
    }

    suspend fun writeText(
        id: String,
        path: String,
        text: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.writeText(workspace.root, path, text, overwrite)
    }

    /** Creates a directory (and missing parents) in [area] — the primitive behind "new folder". */
    suspend fun createDirectory(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): WorkspaceFileEntry = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.createDirectory(workspace.root, path, area)
    }

    /**
     * Read text for in-app preview/editing, supports two storage areas.
     * FILES area goes to [WorkspaceManager.readText] (comes with size protection); LINUX area is read into memory through exportFile,
     * Therefore, the size of the LINUX area is explicitly limited here to prevent large files from overwhelming the memory.
     */
    suspend fun readTextForPreview(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): String = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        when (area) {
            WorkspaceStorageArea.FILES -> manager.readText(workspace.root, path)
            WorkspaceStorageArea.LINUX -> {
                val size = manager.fileSize(workspace.root, path, area)
                require(size <= MAX_PREVIEW_BYTES) {
                    "The file is too large and cannot be previewed (${size} bytes)"
                }
                ByteArrayOutputStream().use { out ->
                    manager.exportFile(workspace.root, path, area, out)
                    out.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    suspend fun importFile(
        id: String,
        area: WorkspaceStorageArea,
        destinationPath: String,
        fileName: String,
        inputStream: InputStream,
    ): WorkspaceFileEntry = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.importFile(workspace.root, destinationPath, area, fileName, inputStream)
    }

    suspend fun fileSize(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ): Long = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.fileSize(workspace.root, path, area)
    }

    suspend fun resolveFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
    ) = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.resolveFile(workspace.root, path, area)
    }

    /**
     * Batch F - the root directory of the FILES area of ​​the workspace (not a file).
     *
     * The task snapshot needs to copy the entire directory. [resolveFile] only accepts file paths, so open one separately. Returns null if the workspace does not exist
     * Instead of throwing an exception: Snapshots are a "regret medicine". If you can't get the directory, you just don't take a snapshot. It shouldn't prevent a round of tasks from starting.
     */
    suspend fun filesDir(id: String): java.io.File? = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: return@withContext null
        manager.ensureWorkspace(workspace.root)
        manager.filesDir(workspace.root)
    }

    suspend fun exportFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        outputStream: OutputStream,
    ) = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.exportFile(workspace.root, path, area, outputStream)
    }

    /** Read the file size according to the absolute path in Rootfs, support /workspace, bind mount and Rootfs internal path */
    suspend fun rootfsFileSize(
        id: String,
        path: String,
    ): Long = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.rootfsFileSize(workspace.root, path)
    }

    /** The actual shell path used to execute commands within Rootfs (/bin/bash or /bin/sh) */
    suspend fun rootfsShell(id: String): String = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.rootfsShell(workspace.root)
    }

    /** Export file contents according to the absolute path in Rootfs, supporting /workspace, bind mount and Rootfs internal paths */
    suspend fun exportRootfsFile(
        id: String,
        path: String,
        outputStream: OutputStream,
    ) = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.exportRootfsFile(workspace.root, path, outputStream)
    }

    /** Recursively list the directory tree according to the absolute path within Rootfs, supporting /workspace, bind mount and Rootfs internal paths */
    suspend fun readFolderTree(
        id: String,
        path: String,
    ): WorkspaceTreeResult = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.rootfsTree(workspace.root, path)
    }

    suspend fun deleteFile(
        id: String,
        area: WorkspaceStorageArea,
        path: String,
        recursive: Boolean,
    ): Boolean {
        val deleted = withContext(Dispatchers.IO) {
            val workspace = dao.getById(id) ?: return@withContext false
            manager.deleteFile(workspace.root, path, recursive, area)
        }
        return deleted
    }

    suspend fun moveFile(
        id: String,
        source: String,
        target: String,
        overwrite: Boolean,
    ): WorkspaceFileEntry = withContext(Dispatchers.IO) {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        manager.ensureWorkspace(workspace.root)
        manager.moveFile(workspace.root, source, target, overwrite)
    }

    suspend fun executeCommand(
        id: String,
        command: String,
        cwd: String = "",
        timeoutMillis: Long = WorkspaceManager.DEFAULT_COMMAND_TIMEOUT_MS,
        stdin: ByteArray? = null,
    ): WorkspaceCommandResult {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        // runInterruptible converts coroutine cancellation into thread interruption, thereby interrupting the blocked Process.waitFor and killing the process
        return runInterruptible(Dispatchers.IO) {
            manager.ensureWorkspace(workspace.root)
            manager.executeCommand(
                workspace.root, command, cwd, timeoutMillis, stdin,
                shellCompatibilityMode = workspace.shellCompatibilityMode,
            )
        }
    }

    /**
     * Starts installing RikkaLaw package bundles inside the PRoot rootfs as a background
     * process (apt or apk; can take many minutes). Poll it with [backgroundStatus]; output
     * carries `## STEP i/n` markers (see [me.rerere.workspace.BootstrapProfile.parseStep]).
     */
    suspend fun startBootstrap(
        id: String,
        profiles: Collection<me.rerere.workspace.BootstrapProfile>,
    ): BackgroundStatus {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        withContext(Dispatchers.IO) {
            manager.ensureWorkspace(workspace.root)
            val f = java.io.File(manager.filesDir(workspace.root), ".rikkalaw/bootstrap.sh")
            f.parentFile?.mkdirs()
            f.writeText(me.rerere.workspace.BootstrapProfile.script(profiles))
        }
        return startBackground(id, "sh ${me.rerere.workspace.BootstrapProfile.SCRIPT_PATH}")
    }

    /** A bootstrap run that is still going (e.g. after leaving and reopening the screen). */
    suspend fun runningBootstrap(id: String): BackgroundStatus? =
        runCatching { listBackground(id) }.getOrDefault(emptyList())
            .lastOrNull { it.running && it.command.contains(".rikkalaw/bootstrap.sh") }

    suspend fun startBackground(
        id: String,
        command: String,
        cwd: String = "",
    ): BackgroundStatus {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        // Contrary to executeCommand using runInterruptible: canceling there means killing the foreground process, here
        // The process is a background task that continues to run after the tool call ends. Cancellation (such as the sharing of outer withTimeoutOrNull
        // turn budget expires) must not interrupt the startup or discard the ID just obtained, otherwise the process has already started (the port has been bound/quota
        // occupied), but the caller can never get the id to query or kill it. NonCancellable allows the startup + registration step
        // It cannot be canceled and the results will not be discarded; Dispatchers.IO still only starts the blocked process and moves it to the background thread.
        return withContext(NonCancellable + Dispatchers.IO) {
            manager.ensureWorkspace(workspace.root)
            manager.startBackground(workspace.root, command, cwd)
        }
    }

    suspend fun backgroundStatus(id: String, taskId: String): BackgroundStatus? {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return withContext(Dispatchers.IO) {
            manager.backgroundStatus(workspace.root, taskId)
        }
    }

    suspend fun listBackground(id: String): List<BackgroundStatus> {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return withContext(Dispatchers.IO) {
            manager.listBackground(workspace.root)
        }
    }

    suspend fun killBackground(id: String, taskId: String): Boolean {
        val workspace = dao.getById(id) ?: error("Workspace not found: $id")
        return withContext(Dispatchers.IO) {
            manager.killBackground(workspace.root, taskId)
        }
    }

    suspend fun delete(id: String): Boolean {
        val workspace = dao.getById(id) ?: return false
        dao.deleteById(id)
        withContext(Dispatchers.IO) {
            manager.deleteWorkspace(workspace.root)
        }
        cleanupAssistantReferences(id)
        return true
    }

    private suspend fun cleanupAssistantReferences(workspaceId: String) {
        settingsStore.update { settings ->
            settings.copy(
                assistants = settings.assistants.map { assistant ->
                    if (assistant.workspaceId?.toString() == workspaceId) {
                        assistant.copy(workspaceId = null)
                    } else {
                        assistant
                    }
                }
            )
        }
    }

    private suspend fun restoreShellState(workspace: WorkspaceEntity) {
        updateShellState(workspace.id, workspace.shellStatus)
    }

    private suspend fun updateShellState(
        workspace: WorkspaceEntity,
        shellStatus: String,
    ) = updateShellState(workspace.id, shellStatus)

    private suspend fun updateShellState(
        workspaceId: String,
        shellStatus: String,
    ) {
        dao.updateShellStatus(
            id = workspaceId,
            shellStatus = shellStatus,
            updatedAt = System.currentTimeMillis(),
        )
    }

    companion object {
        private const val TAG = "WorkspaceRepository"
        private const val MAX_PREVIEW_BYTES = 512L * 1024
    }
}
