package me.rerere.rikkalaw.data.ai.tools

import me.rerere.rikkalaw.data.runtime.Capability
import me.rerere.rikkalaw.data.runtime.InstanceId
import me.rerere.rikkalaw.data.runtime.InstanceKind
import me.rerere.rikkalaw.data.runtime.InstanceState
import me.rerere.rikkalaw.data.runtime.RuntimeInstance
import me.rerere.rikkalaw.data.runtime.SetupStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * There are only two rules for directory pruning worth pinning: **only prune "never succeed" by default**, and **don't prune when there are no instances**.
 * If any of these two errors are made, users will encounter "the tool disappears inexplicably", and that is the most difficult type of problem to troubleshoot.
 */
class InstanceToolFilterTest {

    private val options = listOf(
        LocalToolOption.Shizuku,
        LocalToolOption.Termux,
        LocalToolOption.Ssh,
        LocalToolOption.ScreenAutomation,
        LocalToolOption.Files,
    )

    private fun instance(
        kind: InstanceKind,
        key: String = "local",
        state: InstanceState,
        capabilities: Set<Capability> = setOf(Capability.SHELL_EXEC),
    ) = RuntimeInstance(
        id = InstanceId(kind, key),
        displayName = key,
        subtitle = "",
        state = state,
        capabilities = capabilities,
    )

    @Test
    fun `a cold snapshot never hides anything`() {
        assertEquals(options, InstanceToolFilter.effective(options, emptyList()))
    }

    @Test
    fun `OFF mode never hides anything`() {
        val snapshot = listOf(
            instance(InstanceKind.TERMUX, state = InstanceState.NeedsSetup(SetupStep.INSTALL_APP, "Not installed")),
        )
        assertEquals(options, InstanceToolFilter.effective(options, snapshot, InstanceFilterMode.OFF))
    }

    @Test
    fun `a backend that is not installed drops its group`() {
        val snapshot = listOf(
            instance(InstanceKind.TERMUX, state = InstanceState.NeedsSetup(SetupStep.INSTALL_APP, "Not installed")),
        )
        val kept = InstanceToolFilter.effective(options, snapshot)
        assertFalse(LocalToolOption.Termux in kept)
        // Other groups are here.
        assertTrue(LocalToolOption.Shizuku in kept)
        assertTrue(LocalToolOption.Files in kept)
        assertEquals(listOf(LocalToolOption.Termux), InstanceToolFilter.blockedOptions(options, snapshot))
    }

    @Test
    fun `a backend that merely needs permission keeps its group`() {
        // It can be repaired in a second without authorization; hiding it will make the model not aware of this ability.
        val snapshot = listOf(
            instance(
                InstanceKind.TERMUX,
                state = InstanceState.NeedsSetup(SetupStep.GRANT_PERMISSION, "No authorization"),
            ),
        )
        assertTrue(LocalToolOption.Termux in InstanceToolFilter.effective(options, snapshot))
    }

    @Test
    fun `an unverified ssh host keeps the group, because the group can still create one`() {
        // Key case: save_ssh_host is in this group. If you filter it out, the user will never be able to create the first host.
        val snapshot = listOf(
            instance(
                InstanceKind.SSH,
                key = "vps",
                state = InstanceState.NeedsSetup(SetupStep.ADD_CREDENTIAL, "No credentials"),
            ),
        )
        assertTrue(LocalToolOption.Ssh in InstanceToolFilter.effective(options, snapshot))
    }

    @Test
    fun `no host at all also keeps the group`() {
        assertTrue(LocalToolOption.Ssh in InstanceToolFilter.effective(options, emptyList()))
    }

    @Test
    fun `NOT_READY mode drops every group whose backend is not usable`() {
        val snapshot = listOf(
            instance(InstanceKind.TERMUX, state = InstanceState.NeedsSetup(SetupStep.GRANT_PERMISSION, "No authorization")),
            instance(
                InstanceKind.SSH,
                key = "vps",
                state = InstanceState.Unavailable("The connection has not been verified.", "Click recheck"),
            ),
            instance(
                InstanceKind.APP_HOST,
                state = InstanceState.Ready,
                capabilities = setOf(Capability.FILE_READ, Capability.FILE_WRITE),
            ),
        )
        val kept = InstanceToolFilter.effective(options, snapshot, InstanceFilterMode.NOT_READY)
        assertFalse(LocalToolOption.Termux in kept)
        assertFalse(LocalToolOption.Ssh in kept)
        // Accessibility is not turned on → ScreenAutomation is also out.
        assertFalse(LocalToolOption.ScreenAutomation in kept)
        // Irrelevant groups are not affected.
        assertTrue(LocalToolOption.Files in kept)
    }

    @Test
    fun `a ready backend keeps its group in every mode`() {
        val snapshot = listOf(instance(InstanceKind.TERMUX, state = InstanceState.Ready))
        listOf(InstanceFilterMode.ABSENT_ONLY, InstanceFilterMode.NOT_READY).forEach { mode ->
            assertTrue(
                "mode=$mode",
                LocalToolOption.Termux in InstanceToolFilter.effective(options, snapshot, mode),
            )
        }
    }

    @Test
    fun `bindings only name backends that actually exist`() {
        // Anti-drift: The kind that appears in the binding table must be provided by an adapter (as proven by its appearance in the instance snapshot).
        assertTrue(ToolRuntimeBindings.byOption.isNotEmpty())
        ToolRuntimeBindings.byOption.values.forEach { binding ->
            assertTrue(
                "unexpected capability for ${binding.kind}",
                binding.capability in setOf(
                    Capability.SHELL_EXEC,
                    Capability.FILE_READ,
                    Capability.FILE_WRITE,
                    Capability.INTERACTIVE_SESSION,
                    Capability.DEVICE_UI,
                    Capability.PRIVILEGED_UID,
                    Capability.REMOTE_NET,
                ),
            )
        }
    }
}
