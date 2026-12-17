package me.rerere.rikkalaw.service.mission

import java.io.File

/**
 * Batch I - "Workspace snapshot copy" when the task is forked.
 *
 * The purpose of bifurcation is to "start from the product of this moment and take another path", so the new task must obtain an **independent copy**:
 * If two tasks write to the same directory, they will overwrite each other, and the fork will be meaningless.
 *
 * Only copy the FILES area (user/model work output), not rootfs: rootfs is the tool chain and runtime (several hundred MB,
 * And it is more reasonable for each task to share the same set of interpreters). Copying it will turn "forking" into a disk operation of dozens of minutes.
 *
 *Three protections:
 * - Do not follow symbolic links (to prevent the entire directory outside the workspace from being copied in, and to prevent loops);
 * - If the number of files/total bytes exceeds the upper limit, it will abort and report an error - a half copy is worse than no copy (the model will think that the file is lost);
 * - The target directory must be empty (new workspace) to avoid overwriting the user's existing content.
 */
object MissionForkCopy {

    const val MAX_FILES: Int = 5_000
    const val MAX_BYTES: Long = 200L * 1024L * 1024L

    data class Stats(val files: Int, val bytes: Long)

    /** [IllegalStateException] is thrown when the target is not empty/the upper limit is exceeded, and the caller is responsible for putting the task into the "not started" state. */
    fun copyTree(source: File, target: File): Stats {
        require(source.isDirectory) { "source workspace is not a directory: ${source.path}" }
        target.mkdirs()
        val existing = target.list()?.toList().orEmpty()
        check(existing.isEmpty()) { "target workspace is not empty (${existing.size} entries)" }

        var files = 0
        var bytes = 0L
        val queue = ArrayDeque<Pair<File, File>>()
        queue.addLast(source to target)
        while (queue.isNotEmpty()) {
            val (from, to) = queue.removeFirst()
            val children = from.listFiles().orEmpty()
            for (child in children) {
                // The symbolic link is skipped: it is not a "product", but a pointer to somewhere else.
                if (java.nio.file.Files.isSymbolicLink(child.toPath())) continue
                val destination = File(to, child.name)
                if (child.isDirectory) {
                    destination.mkdirs()
                    queue.addLast(child to destination)
                    continue
                }
                if (!child.isFile) continue
                files++
                bytes += child.length()
                check(files <= MAX_FILES) { "workspace has more than $MAX_FILES files; fork aborted" }
                check(bytes <= MAX_BYTES) { "workspace is larger than ${MAX_BYTES / 1024 / 1024}MB; fork aborted" }
                child.copyTo(destination, overwrite = false)
            }
        }
        return Stats(files = files, bytes = bytes)
    }
}
