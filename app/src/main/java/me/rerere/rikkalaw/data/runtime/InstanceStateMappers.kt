package me.rerere.rikkalaw.data.runtime

import me.rerere.rikkalaw.shizuku.ShizukuStatus
import me.rerere.workspace.WorkspaceShellStatus

/**
 * Termux detection conclusion.
 *
 * Deliberately create a separate enumeration in the runtime package instead of reusing `TermuxIntegration.VerifyResult`: the latter is defined in
 * In `TermuxTool.kt`, that file drags a whole set of Android intent/broadcast dependencies. The adapter is responsible for translation,
 * This layer and [InstanceStateMappers] therefore remain pure Kotlin and can be tested on a bare JVM.
 */
enum class TermuxProbeResult {
    NOT_INSTALLED,
    NO_PERMISSION,
    /** It is installed and has permissions, but Termux refuses external calls: allow-external-apps is not turned on, or Termux is in the background. */
    ALLOW_EXTERNAL_APPS_MISSING,
    OK,
    FAILED,
}

/**
 * The only mapping for backend state enumeration → [InstanceState].
 *
 * Each backend is only translated here once; the adapter does not write copy, and the UI only recognizes four states. Copywriting is the finished sentence for people and models to read.
 * So put it in the map instead of scattered in Composable.
 */
object InstanceStateMappers {

    fun shizuku(status: ShizukuStatus): InstanceState = when (status) {
        ShizukuStatus.NOT_INSTALLED -> InstanceState.NeedsSetup(
            step = SetupStep.INSTALL_APP,
            why = "No Shizuku (or Sui) detected: There are currently no privilege escalation channels.",
        )

        ShizukuStatus.NOT_RUNNING -> InstanceState.NeedsSetup(
            step = SetupStep.START_SERVICE,
            why = "Shizuku is installed, but its service is not running (no binder available).",
        )

        ShizukuStatus.PERMISSION_DENIED -> InstanceState.NeedsSetup(
            step = SetupStep.GRANT_PERMISSION,
            why = "The Shizuku service is running, but this application is not authorized yet.",
        )

        ShizukuStatus.READY -> InstanceState.Ready
    }

    /**
     * Shizuku's ability is two-dimensional: binder only indicates uid 2000 (same level as adb shell),
     * Root also needs to check whether the broker itself is uid 0.
     */
    fun shizukuCapabilities(brokerUid: Int?): Set<Capability> =
        if (brokerUid == 0) {
            setOf(Capability.SHELL_EXEC, Capability.PRIVILEGED_UID)
        } else {
            setOf(Capability.SHELL_EXEC)
        }

    fun workspace(status: WorkspaceShellStatus): InstanceState = when (status) {
        WorkspaceShellStatus.READY -> InstanceState.Ready

        WorkspaceShellStatus.DISABLED -> InstanceState.NeedsSetup(
            step = SetupStep.INSTALL_ROOTFS,
            why = "This workspace does not yet have a Linux environment installed (only the file area is available).",
        )

        WorkspaceShellStatus.INSTALLING -> InstanceState.Busy(
            label = "Installing Linux environment",
            progress = null,
        )

        WorkspaceShellStatus.BROKEN -> InstanceState.Unavailable(
            why = "Corrupted Linux environment: rootfs or working directory is incomplete.",
            recovery = "Click \"Recheck\" on the details page and reinstall rootfs if necessary (the file area will not be affected).",
        )
    }

    /** What is stored in the DB is the enumeration name; if you read an unknown value, it will be treated as damaged, rather than crashing or pretending to be available. */
    fun workspace(statusName: String): InstanceState {
        val parsed = runCatching { WorkspaceShellStatus.valueOf(statusName) }.getOrNull()
        return if (parsed == null) {
            InstanceState.Unavailable(
                why = "Unrecognized environment state: $statusName",
                recovery = "Retest; if still fails, reinstall rootfs.",
            )
        } else {
            workspace(parsed)
        }
    }

    fun termux(probe: TermuxProbeResult?): InstanceState = when (probe) {
        null -> InstanceState.Unavailable(
            why = "Termux integration has not been verified yet.",
            recovery = "Click \"Retest\" to run an echo smoke test.",
        )

        TermuxProbeResult.NOT_INSTALLED -> InstanceState.NeedsSetup(
            step = SetupStep.INSTALL_APP,
            why = "Termux is not installed.",
        )

        TermuxProbeResult.NO_PERMISSION -> InstanceState.NeedsSetup(
            step = SetupStep.GRANT_PERMISSION,
            why = "Termux is installed, but this application does not have RUN_COMMAND permissions.",
        )

        TermuxProbeResult.ALLOW_EXTERNAL_APPS_MISSING -> InstanceState.NeedsSetup(
            step = SetupStep.ENABLE_FEATURE,
            why = "Termux rejected external calls: allow-external-apps is not turned on, or Termux is in the background.",
        )

        TermuxProbeResult.OK -> InstanceState.Ready

        TermuxProbeResult.FAILED -> InstanceState.Unavailable(
            why = "Termux smoke test failed.",
            recovery = "Switch Termux to the foreground and retest; if it still fails, check whether there is an error in the Termux notification.",
        )
    }

    /**
     * SSH host: No credentials means "missing something", having credentials but not verifying them means "haven't tried it", and failure to verify means "broken".
     * These three are three colors on the UI, so they cannot be combined into the same sentence.
     */
    fun ssh(hasCredential: Boolean, lastVerifiedAtMs: Long?, lastError: String?): InstanceState = when {
        !hasCredential -> InstanceState.NeedsSetup(
            step = SetupStep.ADD_CREDENTIAL,
            why = "This host does not yet have a password or private key.",
        )

        lastError != null -> InstanceState.Unavailable(
            why = lastError,
            recovery = "Check the network and credentials and then retest; if prompted that the host key has changed, you need to confirm that it is a new machine.",
        )

        lastVerifiedAtMs == null -> InstanceState.Unavailable(
            why = "The connection has not been verified.",
            recovery = "Click \"Retest\" to do a TCP + handshake test.",
        )

        else -> InstanceState.Ready
    }

    /**
     * The App host does not have "one state", only one set of capabilities: accessibility, storage, and notification reading are independent of each other.
     * It is unavailable when none of the items are available; part of the missing part should be explained clearly by the subtitle, and the whole piece will not be judged as red.
     */
    fun appHost(capabilities: Set<Capability>): InstanceState =
        if (capabilities.isEmpty()) {
            InstanceState.Unavailable(
                why = "No device capabilities are available yet.",
                recovery = "Grant storage in Settings → Permissions; interface automation is required before accessibility services are turned on.",
            )
        } else {
            InstanceState.Ready
        }

    fun appHostCapabilities(
        accessibilityEnabled: Boolean,
        allFilesAccess: Boolean,
    ): Set<Capability> = buildSet {
        if (accessibilityEnabled) add(Capability.DEVICE_UI)
        if (allFilesAccess) {
            add(Capability.FILE_READ)
            add(Capability.FILE_WRITE)
        }
    }

    /** A one-line summary of the app host's capabilities, such as "Accessibility is on · Storage is readable and writable." */
    fun appHostSubtitle(capabilities: Set<Capability>): String {
        val parts = buildList {
            add(if (Capability.DEVICE_UI in capabilities) "Accessibility is on" else "Accessibility is not open")
            add(if (Capability.FILE_WRITE in capabilities) "Storage is readable and writable" else "Storage is not authorized")
        }
        return parts.joinToString(" · ")
    }
}
