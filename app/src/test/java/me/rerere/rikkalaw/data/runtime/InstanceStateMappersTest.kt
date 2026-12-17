package me.rerere.rikkalaw.data.runtime

import me.rerere.rikkalaw.shizuku.ShizukuStatus
import me.rerere.workspace.WorkspaceShellStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * State mapping is the only place in the total abstraction where "each backend writes a sentence", so it is also the place where it is easiest to lie quietly:
 * If a mapping is written incorrectly, the settings page will display green for a backend that cannot be used at all. Pin them here one by one.
 */
class InstanceStateMappersTest {

    @Test
    fun `shizuku maps its four states onto the shared vocabulary`() {
        assertEquals(
            InstanceState.NeedsSetup(SetupStep.INSTALL_APP, "No Shizuku (or Sui) detected: There are currently no privilege escalation channels."),
            InstanceStateMappers.shizuku(ShizukuStatus.NOT_INSTALLED),
        )
        assertTrue(InstanceStateMappers.shizuku(ShizukuStatus.NOT_RUNNING) is InstanceState.NeedsSetup)
        assertTrue(InstanceStateMappers.shizuku(ShizukuStatus.PERMISSION_DENIED) is InstanceState.NeedsSetup)
        assertEquals(InstanceState.Ready, InstanceStateMappers.shizuku(ShizukuStatus.READY))
    }

    @Test
    fun `root is a second dimension of the shizuku instance, not a separate state`() {
        // The binder only proves uid 2000 when it is alive; the broker only has the extra PRIVILEGED_UID when it is root.
        assertEquals(
            setOf(Capability.SHELL_EXEC),
            InstanceStateMappers.shizukuCapabilities(brokerUid = 2000),
        )
        assertEquals(
            setOf(Capability.SHELL_EXEC, Capability.PRIVILEGED_UID),
            InstanceStateMappers.shizukuCapabilities(brokerUid = 0),
        )
        // Unknown uid cannot be used as root.
        assertEquals(
            setOf(Capability.SHELL_EXEC),
            InstanceStateMappers.shizukuCapabilities(brokerUid = null),
        )
    }

    @Test
    fun `workspace installing is busy, broken is unavailable with a recovery hint`() {
        assertTrue(InstanceStateMappers.workspace(WorkspaceShellStatus.INSTALLING) is InstanceState.Busy)

        val broken = InstanceStateMappers.workspace(WorkspaceShellStatus.BROKEN)
        assertTrue(broken is InstanceState.Unavailable)
        assertFalse((broken as InstanceState.Unavailable).recovery.isNullOrBlank())

        val disabled = InstanceStateMappers.workspace(WorkspaceShellStatus.DISABLED)
        assertEquals(SetupStep.INSTALL_ROOTFS, (disabled as InstanceState.NeedsSetup).step)
    }

    @Test
    fun `an unknown stored workspace status is unavailable, never ready`() {
        val state = InstanceStateMappers.workspace("SOMETHING_FROM_A_NEWER_BUILD")
        assertTrue(state is InstanceState.Unavailable)
    }

    @Test
    fun `termux background refusal is actionable setup, not a hard failure`() {
        // RUN_COMMAND times out when in the Termux background, which is reflected in the absence of allow-external-apps.
        // If it is determined to be a fault, the settings page will always be red, but the user actually only needs to switch Termux to the foreground.
        val state = InstanceStateMappers.termux(TermuxProbeResult.ALLOW_EXTERNAL_APPS_MISSING)
        assertEquals(SetupStep.ENABLE_FEATURE, (state as InstanceState.NeedsSetup).step)

        assertEquals(InstanceState.Ready, InstanceStateMappers.termux(TermuxProbeResult.OK))
        assertTrue(InstanceStateMappers.termux(null) is InstanceState.Unavailable)
    }

    @Test
    fun `ssh separates three different situations`() {
        val noCredential = InstanceStateMappers.ssh(
            hasCredential = false,
            lastVerifiedAtMs = null,
            lastError = null,
        )
        assertEquals(SetupStep.ADD_CREDENTIAL, (noCredential as InstanceState.NeedsSetup).step)

        val neverTested = InstanceStateMappers.ssh(
            hasCredential = true,
            lastVerifiedAtMs = null,
            lastError = null,
        )
        assertTrue(neverTested is InstanceState.Unavailable)
        assertTrue((neverTested as InstanceState.Unavailable).why.contains("Not verified yet"))

        val failed = InstanceStateMappers.ssh(
            hasCredential = true,
            lastVerifiedAtMs = null,
            lastError = "Authentication failed",
        )
        assertTrue((failed as InstanceState.Unavailable).why.contains("Authentication failed"))

        assertEquals(
            InstanceState.Ready,
            InstanceStateMappers.ssh(hasCredential = true, lastVerifiedAtMs = 1_000L, lastError = null),
        )
    }

    @Test
    fun `app host is a capability vector, and only fully empty is unavailable`() {
        val none = InstanceStateMappers.appHost(emptySet())
        assertTrue(none is InstanceState.Unavailable)

        val partial = InstanceStateMappers.appHostCapabilities(
            accessibilityEnabled = true,
            allFilesAccess = false,
        )
        assertEquals(setOf(Capability.DEVICE_UI), partial)
        assertEquals(InstanceState.Ready, InstanceStateMappers.appHost(partial))
        assertEquals("Accessibility is on · Storage is not authorized", InstanceStateMappers.appHostSubtitle(partial))
    }

    @Test
    fun `supports requires both the capability and a ready state`() {
        val instance = RuntimeInstance(
            id = InstanceId.local(InstanceKind.TERMUX),
            displayName = "Termux",
            subtitle = "",
            state = InstanceState.NeedsSetup(SetupStep.INSTALL_APP, "Not installed"),
            capabilities = setOf(Capability.SHELL_EXEC),
        )
        assertFalse(instance.supports(Capability.SHELL_EXEC))

        val ready = instance.copy(state = InstanceState.Ready)
        assertTrue(ready.supports(Capability.SHELL_EXEC))
        assertFalse(ready.supports(Capability.PRIVILEGED_UID))
    }
}
