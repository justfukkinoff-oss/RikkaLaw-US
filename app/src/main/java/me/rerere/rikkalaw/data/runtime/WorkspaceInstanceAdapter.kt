package me.rerere.rikkalaw.data.runtime

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.db.entity.WorkspaceEntity
import me.rerere.rikkalaw.data.repository.WorkspaceRepository

/**
 * Workspace Ubuntu: proot + rootfs, one instance per line, key is workspaceId.
 *
 * It has one more relationship than the other four: **Assistant Binding**. `assistant.workspaceId` determines which conversations can be obtained
 * `workspace_*` tool, so the details page must be able to answer "This workspace is used by several assistants" - in the past, you could only go to the assistant settings.
 *
 * [probe] First use Room's shellStatus to give the observation value, and then run proot on the READY workspace.
 * `uname -sr`: The status is green but proot cannot get up. This is the easiest place to deceive people. Deep probing is only available to users
 * Make it clear that when you click "Recheck" (registry TTL protection), list scrolling will not pull up any processes.
 */
class WorkspaceInstanceAdapter(
    private val repository: WorkspaceRepository,
    private val settingsStore: SettingsStore,
    private val clock: () -> Long = System::currentTimeMillis,
) : InstanceAdapter {

    override val kind: InstanceKind = InstanceKind.WORKSPACE

    override fun observe(): Flow<List<RuntimeInstance>> =
        combine(repository.listFlow(), settingsStore.settingsFlow) { workspaces, settings ->
            val bound = settings.assistants
                .mapNotNull { it.workspaceId?.toString() }
                .groupingBy { it }
                .eachCount()
            val wildcard = settings.assistants.count { it.workspaceAll }
            workspaces.map { entity ->
                toInstance(entity, bound[entity.id] ?: 0, wildcard, lastProbeAt = null)
            }
        }

    override suspend fun probe(id: InstanceId?): List<RuntimeInstance> {
        val workspaces = repository.listFlow().first()
        val settings = settingsStore.settingsFlow.first()
        val bound = settings.assistants
            .mapNotNull { it.workspaceId?.toString() }
            .groupingBy { it }
            .eachCount()
        val now = clock()
        val wildcard = settings.assistants.count { it.workspaceAll }
        return workspaces
            .filter { id == null || it.id == id.key }
            .map { entity ->
                val observed = toInstance(entity, bound[entity.id] ?: 0, wildcard, lastProbeAt = now)
                // Only if the status is READY is it worth spending a proot startup to verify; conclusion of DISABLED/BROKEN
                // You don’t need to run the command to know. This deep probe is only reached when the user clicks "Recheck" (registry TTL protection).
                if (observed.isReady) deepCheck(observed) else observed
            }
    }

    /**
     * Really enter proot and run a command.
     *
     * The shellStatus of read-only Room will lie: rootfs is installed and the status is READY, but proot cannot be started or `/bin/bash`
     * Without it, tool invocation will fail and the settings page will remain green. `uname -sr` is the cheapest evidence - you can still use it when you succeed.
     * The kernel version is written in the subtitle.
     */
    private suspend fun deepCheck(instance: RuntimeInstance): RuntimeInstance {
        val result = runCatching {
            repository.executeCommand(instance.id.key, "uname -sr", ".", DEEP_PROBE_TIMEOUT_MS)
        }.getOrElse { t ->
            return instance.copy(
                state = InstanceState.Unavailable(
                    why = "Unable to start in Linux environment: ${t.message ?: "proot failed to start"}.",
                    recovery = "Reinstall rootfs in the workspace details (the file area is not affected), and then recheck.",
                ),
                capabilities = emptySet(),
                lastError = t.message,
            )
        }

        if (result.exitCode != 0 || result.timedOut) {
            val reason = if (result.timedOut) "Command timeout" else "Exit code ${result.exitCode}"
            val detail = result.stderr.trim().take(200).ifBlank { "no stderr" }
            return instance.copy(
                state = InstanceState.Unavailable(
                    why = "The Linux environment can be started, but the command fails ($reason): $detail",
                    recovery = "Open a terminal in the workspace details to confirm that /bin/bash is available; reinstall rootfs if necessary.",
                ),
                capabilities = emptySet(),
            )
        }

        val kernel = result.stdout.trim().ifBlank { "Linux" }
        return instance.copy(subtitle = "$kernel · ${instance.subtitle.substringAfter(" · ", "")}")
    }

    override fun backedToolNames(): Set<String> = setOf(
        "workspace_read_file",
        "workspace_write_file",
        "workspace_edit_file",
        "workspace_create_folder",
        "workspace_read_folder",
        "workspace_shell",
        "workspace_run_background",
        "workspace_background_status",
        "workspace_background_kill",
    )

    private fun toInstance(
        entity: WorkspaceEntity,
        boundAssistants: Int,
        wildcardAssistants: Int,
        lastProbeAt: Long?,
    ): RuntimeInstance {
        val state = InstanceStateMappers.workspace(entity.shellStatus)
        val capabilities = if (state is InstanceState.Ready) {
            setOf(Capability.SHELL_EXEC)
        } else {
            emptySet()
        }
        val binding = buildString {
            append(if (boundAssistants > 0) "Bound by $boundAssistants assistants" else "Unbound helper")
            if (wildcardAssistants > 0) append(" · $wildcardAssistants assistants available all")
        }
        return RuntimeInstance(
            id = InstanceId(InstanceKind.WORKSPACE, entity.id),
            displayName = entity.name,
            subtitle = "${entity.root} · $binding",
            state = state,
            capabilities = capabilities,
            lastProbeAt = lastProbeAt,
        )
    }

    private companion object {
        /** Proot cold start + uname usually within 1 s; 5 s can already distinguish between "slow" and "broken". */
        const val DEEP_PROBE_TIMEOUT_MS = 5_000L
    }
}
