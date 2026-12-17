package me.rerere.rikkalaw.data.runtime

import kotlinx.coroutines.flow.Flow

/**
 * RikkaLaw — runtime instance.
 *
 * An instance is the end where "commands, files, and UI operations are actually executed." There are only five categories of products:
 * App Host/Shizuku(root)/Workspace Ubuntu/SSH Host/Termux. They previously each had a state enumeration,
 * A failure copy and a setting entry are incomparable; here they are converged into the same small model, so that the setting page, physical examination page,
 * Tool gate and prompt word read the same truth value.
 *
 * Design constraints (see together with [InstanceStateMappers] / [InstanceRegistry] in the same batch of this document):
 * - [InstanceState] intentionally has only four states. The difference is written into two **sentences** `why` / `recovery`, not a new enumeration value.
 * Otherwise, the UI and prompt words will need to be changed every time a backend is connected.
 * - Capabilities are vectors ([Capability]). App hosts are naturally multiple and independent of each other; Shizuku’s root is outside the binder
 * Second dimension (the same binder might just be uid 2000). Squeezing into a single Ready string would lie.
 * - This document does not depend on Android, nor on any specific backend, [InstanceStateMappers] and
 * [InstanceRegistry] can be tested on bare JVM.
 */
enum class InstanceKind(val label: String) {
    APP_HOST("App host"),
    SHIZUKU("Shizuku / root"),
    WORKSPACE("Workspace Ubuntu"),
    SSH("SSH host"),
    TERMUX("Termux"),
}

/**
 * kind + key unique.
 *
 * APP_HOST / SHIZUKU / TERMUX are process-level singletons, and the key is always [LOCAL_KEY]; WORKSPACE uses workspaceId.
 * SSH with hostname (primary key of `ssh_hosts`).
 */
data class InstanceId(val kind: InstanceKind, val key: String) {
    /** Stable string keys: used for logging, preference keys, caching. */
    val serial: String get() = "${kind.name.lowercase()}:$key"

    companion object {
        const val LOCAL_KEY = "local"

        fun local(kind: InstanceKind): InstanceId = InstanceId(kind, LOCAL_KEY)
    }
}

/** A step that users can do to "fill in the preconditions". The UI uses it to decide which button to give. */
enum class SetupStep {
    INSTALL_APP,
    START_SERVICE,
    GRANT_PERMISSION,
    INSTALL_ROOTFS,
    ADD_CREDENTIAL,
    ENABLE_FEATURE,
}

/**
 * Four states: ready/to be configured (the user can do it in one step)/in progress/unavailable (it may not work, the reason must be given).
 *
 * Note that the boundary between [Unavailable] and [NeedsSetup] is whether the user knows the next step, not the severity:
 * SSH host "Connection not yet verified" belongs to [Unavailable] (this is not missing something, I just haven't tried it).
 */
sealed interface InstanceState {
    data object Ready : InstanceState

    data class NeedsSetup(val step: SetupStep, val why: String) : InstanceState

    data class Busy(val label: String, val progress: Float? = null) : InstanceState

    data class Unavailable(val why: String, val recovery: String? = null) : InstanceState
}

/** An executive ability. Tool requirements are expressed in terms of capabilities, not in terms of backends - there can be multiple providers of the same capability. */
enum class Capability {
    SHELL_EXEC,
    FILE_READ,
    FILE_WRITE,
    INTERACTIVE_SESSION,
    DEVICE_UI,
    PRIVILEGED_UID,
    REMOTE_NET,
}

/**
 * The current snapshot of an instance.
 *
 * [capabilities] is "what this backend **structural** can do" and has nothing to do with whether it is ready at the moment;
 * Please use [supports] if available, it also requires [state] to be [InstanceState.Ready].
 */
data class RuntimeInstance(
    val id: InstanceId,
    val displayName: String,
    val subtitle: String,
    val state: InstanceState,
    val capabilities: Set<Capability>,
    val lastProbeAt: Long? = null,
    val lastError: String? = null,
) {
    val isReady: Boolean get() = state is InstanceState.Ready

    fun supports(capability: Capability): Boolean = isReady && capability in capabilities

    /** A one-line summary for logging and debugging purposes. */
    fun describe(): String = "$displayName(${id.serial}) = ${state::class.simpleName} $subtitle"
}

/** Execute requests uniformly. P0 only defines the contract, and P2 implements all five backends. */
data class ShellRequest(
    val command: String,
    val timeoutMs: Long,
    val cwd: String? = null,
    val env: Map<String, String> = emptyMap(),
    val maxStdoutBytes: Int = 64 * 1024,
)

data class ShellResult(
    val instance: InstanceId,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false,
    val truncated: Boolean = false,
    val durationMs: Long = 0,
)

/** A "fix it" button on the details page. Execute [InstanceAdapter.invoke]. */
data class InstanceAction(
    val id: String,
    val label: String,
    val step: SetupStep,
    val requiresConfirm: Boolean = false,
)

sealed interface ActionResult {
    data object Done : ActionResult
    data object Unsupported : ActionResult
    data class Launched(val message: String) : ActionResult
    data class Failed(val message: String) : ActionResult
}

/**
 * A backend adapter.
 *
 * [observe] must be cheap: read-only local status (binder life and death, whether the package is installed, shellStatus in Room),
 * Not connected to the Internet, cannot process. The detection of the network/starting process will always go to [probe], and the TTL and solo flight will be done by the registry. It is only allowed in
 * Triggered when the user clicks "Redetect".
 */
interface InstanceAdapter {
    val kind: InstanceKind

    fun observe(): Flow<List<RuntimeInstance>>

    /**
     *Real detection. [id] is null to represent all instances of this backend.
     *
     * The implementation must handle the exception by itself: if it cannot be detected, write the reason into [InstanceState.Unavailable] and do not throw it——
     * The settings page should not crash due to an SSH timeout.
     */
    suspend fun probe(id: InstanceId? = null): List<RuntimeInstance>

    /** The tool name supported by this backend (for display on the details page, not the gated truth value). */
    fun backedToolNames(): Set<String> = emptySet()

    /** Repair actions that can be clicked in the current state. */
    fun actions(id: InstanceId): List<InstanceAction> = emptyList()

    /** Execute one of [actions]. Not supported by default, coverage based on capabilities is implemented. */
    suspend fun invoke(id: InstanceId, actionId: String): ActionResult = ActionResult.Unsupported

    /** Let [observe] re-emit when the status source changes (binder death, package addition or deletion, DB change). */
    fun invalidate() {}
}

/** The smallest execution surface shared by the five backends. The App host does not have a shell, and the call has [ActionResult.Unsupported] semantics. */
interface ShellExecutor {
    val instance: InstanceId

    suspend fun exec(request: ShellRequest): ShellResult
}
