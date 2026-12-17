package me.rerere.rikkalaw.data.mission

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import me.rerere.rikkalaw.runtime.util.JsonInstant
import java.io.File
import java.nio.file.Files

/**
 * Batch F — A file snapshot of the task workspace taken before a round begins.
 *
 * Reason for existence: If the task goes astray, you must be able to go back. RunCheckpoint when the task is running only solves the problem of "continuation of process after death".
 * There is no solution to "I shouldn't have gone in this direction five hours ago." Therefore, before each round of running, copy the entire FILES area of ​​the workspace to the application private
 * Directory, the entire copy will be replaced when rolling back.
 *
 *Three hard rules:
 * 1. **Do not touch the rootfs/LINUX area**: Only snapshot the FILES area (where the model is generated). If the rootfs is too large, the snapshot cannot be moved.
 * 2. **There is an upper limit**: If the number of files/total bytes exceeds the threshold, the entire file will be skipped and the reason will be recorded. Never half a snapshot (half recovery is worse than no recovery).
 * 3. **Take a picture of yourself before rolling back**: Restoration will overwrite the current content with a snapshot, and save the current state as `pre_restore` before overwriting.
 * Snapshot, so "rollback" itself can also be rolled back.
 *
 * Metadata is stored in `index.json` (one copy per task, atomic replacement), not in the database - this way the entire set of functions does not require schema migration.
 */
class MissionSnapshotStore(
    private val baseDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxTotalBytes: Long = DEFAULT_MAX_BYTES,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
    private val keep: Int = DEFAULT_KEEP,
) {

    private val lock = Mutex()

    /** The result of a snapshot. */
    sealed interface CaptureResult {
        /** Saved. */
        data class Saved(val snapshot: MissionSnapshot) : CaptureResult

        /** The workspace is empty (it was like this before the first round) and there is nothing to save - not an error. */
        object Empty : CaptureResult

        /** Skipped, [reason] is the Chinese reason for the user to see. */
        data class Skipped(val reason: String) : CaptureResult
    }

    /** The result of a recovery. */
    sealed interface RestoreResult {
        /** The recovery is successful, [fileCount] is the number of files replaced, and [safetySnapshotId] is the copy saved before overwriting. */
        data class Restored(
            val fileCount: Int,
            val safetySnapshotId: String?,
        ) : RestoreResult

        data class Failed(val reason: String) : RestoreResult
    }

    /** All snapshots of this task, latest first. */
    suspend fun list(missionId: String): List<MissionSnapshot> = withContext(Dispatchers.IO) {
        lock.withLock { readIndex(missionId).sortedByDescending { it.createdAt } }
    }

    /**
     * Save the entire current content of [filesDir] as a snapshot. The round number automatically takes "the largest existing round + 1".
     *
     * [note] Used to distinguish the source: write `round_start` for the normal round, and `pre_restore` for the one before recovery.
     */
    suspend fun capture(
        filesDir: File,
        missionId: String,
        note: String = "round_start",
    ): CaptureResult = withContext(Dispatchers.IO) {
        lock.withLock { captureLocked(filesDir, missionId, note) }
    }

    /**
     * Overwrite [filesDir] with [snapshot].
     *
     * First take a `pre_restore` snapshot of the current state (continue to restore if it fails - the user's intention is clear), and then clear the target
     * Directory, copy the snapshot contents back. The entire process is locked in the workspace mutex to avoid two recovery fights.
     */
    suspend fun restore(
        filesDir: File,
        snapshot: MissionSnapshot,
    ): RestoreResult = withContext(Dispatchers.IO) {
        lock.withLock {
            val source = File(snapshot.dir)
            if (!source.isDirectory) {
                return@withLock RestoreResult.Failed("The snapshot directory no longer exists: ${snapshot.dir}")
            }
            val safety = when (val captured = captureLocked(filesDir, snapshot.missionId, "pre_restore")) {
                is CaptureResult.Saved -> captured.snapshot.id
                else -> null
            }
            runCatching {
                filesDir.listFiles()?.forEach { child -> deleteTreeSafely(child) }
                filesDir.mkdirs()
                copyTree(source, filesDir)
            }.fold(
                onSuccess = { RestoreResult.Restored(fileCount = snapshot.fileCount, safetySnapshotId = safety) },
                onFailure = { RestoreResult.Failed("Recovery failed: ${it.message ?: it::class.simpleName}") },
            )
        }
    }

    /** When a task is deleted, all its snapshot directories are cleared. */
    suspend fun purge(missionId: String): Boolean = withContext(Dispatchers.IO) {
        lock.withLock { deleteTreeSafely(File(baseDir, missionId)); true }
    }

    // ---------------------------------------------------------------------------------------
    // internals
    // ---------------------------------------------------------------------------------------

    private fun captureLocked(filesDir: File, missionId: String, note: String): CaptureResult {
        if (!filesDir.isDirectory) return CaptureResult.Empty

        // Symlinks are neither counted nor followed: a link to a directory would be walked (a
        // self-referential one loops forever) and a link to a file would be counted as workspace
        // data it is not. The workspace is a shell sandbox — venv / npm leave links everywhere.
        val files = filesDir.walkTopDown()
            .onEnter { !isSymlink(it) }
            .filter { !isSymlink(it) && it.isFile }
            .toList()
        if (files.isEmpty()) return CaptureResult.Empty

        if (files.size > maxFiles) {
            return CaptureResult.Skipped("Too many files (${files.size} > $maxFiles), skipping snapshots this round")
        }
        val totalBytes = files.sumOf { it.length() }
        if (totalBytes > maxTotalBytes) {
            return CaptureResult.Skipped(
                "The work area is too large (${totalBytes / 1024 / 1024}MB > ${maxTotalBytes / 1024 / 1024}MB), and the snapshot is skipped in this round"
            )
        }

        val index = readIndex(missionId).toMutableList()
        val round = (index.maxOfOrNull { it.round } ?: 0) + 1
        val createdAt = clock()
        val id = "r$round-$createdAt"
        val dir = File(File(baseDir, missionId), id)
        runCatching {
            deleteTreeSafely(dir)
            copyTree(filesDir, dir)
        }.onFailure {
            deleteTreeSafely(dir)
            return CaptureResult.Skipped("Snapshot write failed: ${it.message ?: it::class.simpleName}")
        }

        val snapshot = MissionSnapshot(
            id = id,
            missionId = missionId,
            round = round,
            dir = dir.absolutePath,
            fileCount = files.size,
            totalBytes = totalBytes,
            createdAt = createdAt,
            note = note,
        )
        index += snapshot
        val pruned = prune(index)
        writeIndex(missionId, pruned)
        return CaptureResult.Saved(snapshot)
    }

    /** Only keep the latest [keep] picture (including the one you just saved), and delete the older directories together. */
    private fun prune(index: List<MissionSnapshot>): List<MissionSnapshot> {
        if (index.size <= keep) return index
        val sorted = index.sortedByDescending { it.createdAt }
        val survivors = sorted.take(keep)
        sorted.drop(keep).forEach { old -> runCatching { deleteTreeSafely(File(old.dir)) } }
        return survivors.sortedBy { it.createdAt }
    }

    private fun readIndex(missionId: String): List<MissionSnapshot> {
        val file = indexFile(missionId)
        if (!file.isFile) return emptyList()
        return runCatching {
            JsonInstant.decodeFromString<List<MissionSnapshot>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(missionId: String, snapshots: List<MissionSnapshot>) {
        val file = indexFile(missionId)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(JsonInstant.encodeToString(snapshots))
        if (!temp.renameTo(file)) {
            // On some file systems, rename to an existing target will fail: delete it and rename it again.
            file.delete()
            temp.renameTo(file)
        }
    }

    private fun indexFile(missionId: String): File = File(File(baseDir, missionId), INDEX_NAME)

    /** Recursive copy; symbolic links are skipped directly (no following, no copying, avoiding dragging things outside the workspace into the snapshot). */
    private fun copyTree(source: File, target: File) {
        // The check has to be explicit: `File.isFile` / `isDirectory` FOLLOW the link, so without
        // this a symlink to an outside file was copied (content and all) and a symlink to a
        // directory was descended into.
        if (isSymlink(source)) return
        if (source.isDirectory) {
            target.mkdirs()
            source.listFiles()?.forEach { child -> copyTree(child, File(target, child.name)) }
        } else if (source.isFile) {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }

    /** True when [file] is a symlink. Never follows it. */
    private fun isSymlink(file: File): Boolean =
        runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)

    /**
     * Deletes [file] without ever following a symlink.
     *
     * `File.deleteRecursively()` treats a symlink-to-directory as a directory and deletes the
     * *target's* contents, so one `ln -s ~/Documents loop` in a workspace turned "restore this
     * mission's files" into "wipe an unrelated directory". A link is removed as a link.
     */
    private fun deleteTreeSafely(file: File) {
        val path = file.toPath()
        if (isSymlink(file)) {
            runCatching { Files.deleteIfExists(path) }
            return
        }
        if (file.isDirectory) {
            file.listFiles()?.forEach { child -> deleteTreeSafely(child) }
        }
        runCatching { Files.deleteIfExists(path) }
    }

    companion object {
        /** A single task can retain at most this many snapshots (the more, the more space it takes up, and rollback usually only requires the most recent rounds). */
        const val DEFAULT_KEEP: Int = 12

        /** The total byte limit for a single snapshot. Skip if it exceeds - half snapshot will make the rollback "look successful but actually lose the file". */
        const val DEFAULT_MAX_BYTES: Long = 128L * 1024 * 1024

        /** The maximum number of files in a single snapshot. */
        const val DEFAULT_MAX_FILES: Int = 5_000

        const val INDEX_NAME: String = "index.json"
    }
}

/**
 * Metadata for a snapshot. `dir` saves the absolute path: the application private directory remains unchanged after restarting, and has one less layer of analysis than saving the relative path.
 */
@Serializable
data class MissionSnapshot(
    val id: String,
    val missionId: String,
    /** Which round was taken before the start (starting from 1; the `pre_restore` one uses the maximum round at that time + 1). */
    val round: Int,
    val dir: String,
    val fileCount: Int,
    val totalBytes: Long,
    val createdAt: Long,
    /** `round_start` / `pre_restore`. */
    val note: String = "round_start",
) {
    val isSafetyCopy: Boolean get() = note == "pre_restore"
}
