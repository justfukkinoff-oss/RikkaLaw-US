package me.rerere.rikkalaw.subagent

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rerere.rikkalaw.runtime.util.JsonInstant

/**
 * The third piece of G batch - placement of sub-agent run.
 *
 * Why is it needed: `SubAgentRegistry` is pure memory. Once the process dies, `subagent_list` will be empty.
 * `subagent_get` / `subagent_send` all report unknown_id. But **the session itself is persistent** (conversations, usage,
 
 * This is unacceptable in a system that runs for several hours.
 *
 * Method: Run one JSON file and place it in the application private directory. Deliberately **not creating a table** - the reason is the same as the task snapshot:
 * This is runtime bookkeeping, not a business entity. Adding a table requires a whole set of costs for schema migration, DAO, and testing fake.
 * The only capabilities required here are "read by id, list recent, write first, delete first".
 *
 * All failures will be swallowed up: placing the order is based on observation ability, not a prerequisite for execution. If I can’t write, I will degrade to today’s behavior (can’t find it after restarting),
 * Never let a dispatch fail because the disk is full.
 */
class SubAgentRunStore(
    private val baseDir: File,
    private val keep: Int = DEFAULT_KEEP,
) {

    private val mutex = Mutex()

    /** Save/overwrite a run. The final state and state changes all go here, write later and overwrite first. */
    suspend fun save(run: SubAgentRun) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                baseDir.mkdirs()
                val file = fileFor(run.id)
                val temp = File(baseDir, "${file.name}.tmp")
                temp.writeText(JsonInstant.encodeToString(run))
                if (!temp.renameTo(file)) {
                    file.delete()
                    temp.renameTo(file)
                }
                pruneLocked()
            }
            Unit
        }
    }

    /** Read by id; returns null if it does not exist or is damaged. */
    suspend fun load(runId: String): SubAgentRun? = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val file = fileFor(runId)
                if (!file.isFile) return@runCatching null
                JsonInstant.decodeFromString<SubAgentRun>(file.readText())
            }.getOrNull()
        }
    }

    /** The most recent run, the newest first. */
    suspend fun list(): List<SubAgentRun> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                baseDir.listFiles()
                    .orEmpty()
                    .filter { it.isFile && it.name.endsWith(JSON_SUFFIX) }
                    .mapNotNull { file ->
                        runCatching {
                            JsonInstant.decodeFromString<SubAgentRun>(file.readText())
                        }.getOrNull()
                    }
                    .sortedByDescending { it.startedAtMs }
            }.getOrDefault(emptyList())
        }
    }

    suspend fun delete(runId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { fileFor(runId).delete() }
            Unit
        }
    }

    private fun fileFor(runId: String): File =
        File(baseDir, runId.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + JSON_SUFFIX)

    /**
     * If there are more than [keep] items, delete the oldest one. Use run's own `startedAtMs` for sorting, without using the file mtime -
     * When writing several items in the same millisecond, mtime cannot tell the order and will delete the wrong item just written. Files that cannot be read are returned to mtime.
     */
    private fun pruneLocked() {
        val files = baseDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(JSON_SUFFIX) }
            ?: return
        if (files.size <= keep) return
        val ranked = files.map { file ->
            val startedAt = runCatching {
                JsonInstant.decodeFromString<SubAgentRun>(file.readText()).startedAtMs
            }.getOrDefault(file.lastModified())
            file to startedAt
        }.sortedByDescending { it.second }
        ranked.drop(keep).forEach { (file, _) -> runCatching { file.delete() } }
    }

    companion object {
        /** How many runs are kept in the single task directory. Wider than the LRU of the registry: disks are cheap, not very expensive to find. */
        const val DEFAULT_KEEP: Int = 80

        const val JSON_SUFFIX: String = ".json"
    }
}

/**
 * Process level drop entry.
 *
 * Using objects instead of adding parameters to the [SubAgentEngine] / tool structure is to allow this layer to be "degenerated into pure memory without installation":
 * JVM tooling and unit tests are not installed, and the behavior is exactly the same as before; the application is installed once when it is started, and the entire link automatically takes effect.
 * Consistent with the existing pattern of `SubAgentDepths` / `ConversationSystemAddendum`.
 */
object SubAgentRunPersistence {

    @Volatile
    private var store: SubAgentRunStore? = null

    /** Called once when the application starts; repeated call coverage (the temporary directory in the test will be used). */
    fun install(baseDir: File) {
        store = SubAgentRunStore(baseDir)
    }

    fun isInstalled(): Boolean = store != null

    /** Write a run to the disk; it is no-op when the store is not installed. Never throw away. */
    suspend fun save(run: SubAgentRun) {
        runCatching { store?.save(run) }
    }

    /**
     * Read an item by id. The fact that there are still RUNNING/PENDING records on the disk means that the previous process died in the middle ——
     * Processed by process loss, consistent with `AgentRunBootRecovery`'s processing of the ledger, otherwise it will always display "Running".
     */
    suspend fun load(runId: String): SubAgentRun? {
        val loaded = runCatching { store?.load(runId) }.getOrNull() ?: return null
        return recovered(loaded)
    }

    /** Recent run; bad files are skipped one by one. */
    suspend fun list(): List<SubAgentRun> =
        runCatching { store?.list() }.getOrNull().orEmpty().map(::recovered)

    /** Tested with "Clear Subagent History". */
    fun resetForTests() {
        store = null
    }

    /**
     * If the process is lost, the run directly changes the status to FAILED: what the caller (list/get/send) gets must be **interpretable**
     * A final state, not a RUNNING that goes around forever.
     */
    private fun recovered(run: SubAgentRun): SubAgentRun {
        if (run.status != SubAgentStatus.RUNNING && run.status != SubAgentStatus.PENDING) return run
        return run.copy(
            status = SubAgentStatus.FAILED,
            error = "process lost: the app was restarted while this sub-agent was running",
            finishedAtMs = run.finishedAtMs ?: System.currentTimeMillis(),
        )
    }
}
