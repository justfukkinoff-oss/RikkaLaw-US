package me.rerere.rikkalaw.data.runtime

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Unified failure envelope for five backends.
 *
 * Before this, only Shizuku got the shape right (`{error, recovery}`), and the other four wrote their own things: SSH has
 * `tcp_unreachable` / `auth_failed` / `host_key_changed` three types, Termux is `termux_not_installed`
 * and so on, the workspace directly throws an exception. Every time a new backend is connected to the model, one needs to be learned.
 *
 * There are only three contracts made here:
 * 1. Failure must include `error`, and must include `recovery` (an executable next step). Missing recovery error
 * There is no information for the model - it can only guess.
 * 2. **The instance of failure** is written in `instance` (`kind:key` form), and `state` is added to indicate which of the four states.
 * 3. Existing key names will not be changed. `decorate` only appends, so it relies on the old prompt words of `error` / `recovery`,
 * Old tests and `ToolExecutionRetryPolicy` are not affected.
 *
 * Pure Kotlin (only relies on kotlinx.serialization), testable on bare JVM.
 */
object InstanceEnvelopes {

    /** Error code when the instance is not ready. It is different from the backend’s own specific error code (`auth_failed`, etc.). */
    const val ERROR_NOT_READY = "instance_not_ready"

    /** The backend fails but the tool layer does not provide a more specific error code. */
    const val ERROR_GENERIC = "instance_error"

    /**
     * A catch-all sentence when recovery is missing. It must point to an interface that users can actually operate, otherwise it is equivalent to letting the model talk to itself.
     */
    const val GENERIC_RECOVERY =
        "Open Settings → Run Instance to check the status of the instance; fix it and try again."

    fun stateName(state: InstanceState): String = when (state) {
        InstanceState.Ready -> "ready"
        is InstanceState.NeedsSetup -> "needs_setup"
        is InstanceState.Busy -> "busy"
        is InstanceState.Unavailable -> "unavailable"
    }

    /** The instance is not available at the moment: the tool failed before execution, due to status rather than command. */
    fun notReady(instance: RuntimeInstance): JsonObject = notReady(instance.id, instance.state)

    fun notReady(id: InstanceId, state: InstanceState): JsonObject = buildJsonObject {
        put("error", ERROR_NOT_READY)
        put("instance", id.serial)
        put("state", stateName(state))
        when (state) {
            is InstanceState.NeedsSetup -> {
                put("step", state.step.name.lowercase())
                put("why", state.why)
                put("recovery", recoveryFor(id.kind, state.step))
            }

            is InstanceState.Unavailable -> {
                put("why", state.why)
                put("recovery", state.recovery ?: GENERIC_RECOVERY)
            }

            is InstanceState.Busy -> {
                put("why", state.label)
                put("recovery", "Wait for it to complete and try again; the installation progress is in the instance details in Settings → Running Instances.")
            }

            InstanceState.Ready -> {
                put("why", "The instance reports that it is ready, but this call still fails.")
                put("recovery", GENERIC_RECOVERY)
            }
        }
    }

    /** A unified way of writing the failure of the backend itself (no status to report, only reasons). */
    fun failure(
        id: InstanceId,
        error: String,
        recovery: String? = null,
        extras: JsonObject? = null,
    ): JsonObject = buildJsonObject {
        put("error", error)
        put("instance", id.serial)
        put("recovery", recovery ?: GENERIC_RECOVERY)
        extras?.forEach { (key, value) -> if (key !in RESERVED) put(key, value) }
    }

    /**
     * Append `instance` / `state` (supplemented if recovery is missing) to an **existing** error envelope without changing any existing keys.
     *
     * Non-failed envelopes (without `error`) are returned as is: the structure of the successful result is determined by each tool and is not touched here.
     * If there is already `instance`, it will be returned as is to avoid the same layer being packaged twice.
     */
    fun decorate(
        json: JsonObject,
        id: InstanceId,
        state: InstanceState? = null,
    ): JsonObject {
        if (json[ERROR_KEY] == null) return json
        if (json[INSTANCE_KEY] != null) return json

        return buildJsonObject {
            put(INSTANCE_KEY, id.serial)
            if (state != null) put(STATE_KEY, stateName(state))
            json.forEach { (key, value) ->
                if (key != INSTANCE_KEY && key != STATE_KEY) put(key, value)
            }
            if (json[RECOVERY_KEY] == null) put(RECOVERY_KEY, GENERIC_RECOVERY)
        }
    }

    /** Only determine whether an envelope is a failed envelope - use it for both testing and gating to avoid writing `containsKey` separately. */
    fun isFailure(json: JsonObject): Boolean = json[ERROR_KEY]?.let {
        runCatching { it.jsonPrimitive.content }.getOrNull()?.isNotBlank() == true
    } ?: false

    private fun recoveryFor(kind: InstanceKind, step: SetupStep): String = when (step) {
        SetupStep.INSTALL_APP -> when (kind) {
            InstanceKind.TERMUX -> "Install Termux (official GitHub releases, not the Play Store version) and try again."
            InstanceKind.SHIZUKU -> "Install Shizuku or Sui, start its service and try again."
            else -> "Install the applications this instance depends on first, and then try again."
        }

        SetupStep.START_SERVICE -> "Start the corresponding service and try again; if necessary, bring that application to the foreground."
        SetupStep.GRANT_PERMISSION -> "Complete authorization in this instance in Settings → Running Instances and try again."
        SetupStep.INSTALL_ROOTFS -> "Install the Linux environment in the workspace details (the file area is not affected) and try again after completion."
        SetupStep.ADD_CREDENTIAL -> "Fill in a password or private key and try again; you can also ask the user to provide the credentials first."
        SetupStep.ENABLE_FEATURE -> "Follow the prompts to turn on the corresponding switch (such as Termux's allow-external-apps) and try again."
    }

    private const val ERROR_KEY = "error"
    private const val RECOVERY_KEY = "recovery"
    private const val INSTANCE_KEY = "instance"
    private const val STATE_KEY = "state"

    private val RESERVED = setOf(ERROR_KEY, RECOVERY_KEY, INSTANCE_KEY, STATE_KEY)
}
