package me.rerere.rikkalaw.data.ai.tools

import me.rerere.rikkalaw.data.runtime.InstanceState
import me.rerere.rikkalaw.data.runtime.RuntimeInstance
import me.rerere.rikkalaw.data.runtime.SetupStep

/** How strongly the directory is trimmed by instance status. */
enum class InstanceFilterMode {
    /** No cutting. One-click rollback when something goes wrong. */
    OFF,

    /**
     
     *
     * This is the default value, see the description of [InstanceToolFilter] for the reason. It will not be cut pending authorization, rootfs installation, or verification.
     */
    ABSENT_ONLY,

    /**
     * Even "not possible at the moment" has been eliminated (unauthorized, rootfs is not installed, SSH is not verified).
     *
     * Experimental: The directory will jitter with the status, and tools seen by the model in the previous round may disappear in this round. It is not recommended to enable it by default.
     */
    NOT_READY,
}

/**
 * Cut tool directory according to running instance status.
 *
 * ## Why only "definitely impossible" is cut by default?
 *
 * `LocalToolGates` has already demonstrated that the directory is fed to embedding retrieval, size is not the key, ranking is, so
 * "Hide temporarily unavailable groups" has no benefit. There is only one really harmful situation: the tool can never succeed but is still in the catalog,
 * The model repeatedly picks it and fails repeatedly. In that case, the backend application is not installed.
 *
 * "No authorization/no rootfs installed/no verification" do not belong to this category - they may be fixed by the user in the next second,
 * Moreover, if the call fails, a unified envelope (P2) with `recovery` will be returned, which is more informative than "cannot see this ability".
 *
 * ## Do not cut when there is no instance
 *
 * SSH does not cut the `Ssh` group when there is no host: there are `save_ssh_host` / `list_ssh_hosts` in that group,
 * is used to create the first host. Filtering it out will make the "add host" task never happen.
 *
 * Pure Kotlin, testable on bare JVM.
 */
object InstanceToolFilter {

    val DEFAULT_MODE: InstanceFilterMode = InstanceFilterMode.ABSENT_ONLY

    fun effective(
        options: List<LocalToolOption>,
        instances: List<RuntimeInstance>,
        mode: InstanceFilterMode = DEFAULT_MODE,
    ): List<LocalToolOption> {
        if (mode == InstanceFilterMode.OFF || instances.isEmpty()) return options
        val blocked = blockedOptions(options, instances, mode).toSet()
        return options.filterNot { it in blocked }
    }

    /** The cut group. The reason for being independent is to be able to explain clearly "why several tools are missing" in the settings page/log. */
    fun blockedOptions(
        options: List<LocalToolOption>,
        instances: List<RuntimeInstance>,
        mode: InstanceFilterMode = DEFAULT_MODE,
    ): List<LocalToolOption> {
        if (mode == InstanceFilterMode.OFF || instances.isEmpty()) return emptyList()
        return options.filter { isBlocked(it, instances, mode) }
    }

    private fun isBlocked(
        option: LocalToolOption,
        instances: List<RuntimeInstance>,
        mode: InstanceFilterMode,
    ): Boolean {
        val binding = ToolRuntimeBindings.bindingFor(option) ?: return false
        val candidates = instances.filter { it.id.kind == binding.kind }
        // There is not a single instance of this backend: the management class tools in the group are still available (see class documentation).
        if (candidates.isEmpty()) return false

        return when (mode) {
            InstanceFilterMode.OFF -> false

            InstanceFilterMode.ABSENT_ONLY -> candidates.all { instance ->
                val state = instance.state
                state is InstanceState.NeedsSetup && state.step == SetupStep.INSTALL_APP
            }

            InstanceFilterMode.NOT_READY -> candidates.none { it.supports(binding.capability) }
        }
    }
}
