package me.rerere.rikkalaw.data.ai.tools

import me.rerere.rikkalaw.data.runtime.Capability
import me.rerere.rikkalaw.data.runtime.InstanceKind

/**
 * Toolset → The ability to run instances on which it depends.
 *
 * Just remember **structural dependencies**: the tools of this group are meaningless without that backend. So the watch is small and deliberately conservative -
 * A growing table is worse than no table at all, because the cost of filtering errors (capacity disappearing from the directory) is much greater than giving a few more tools.
 *
 * Things not registered here:
 * - Tools that only take ordinary runtime permissions (camera, positioning, SMS...): permissions are a matter of system dialog boxes, and will be given if the call fails
 * Readable errors are better than "quietly invisible".
 * - Management tools (`save_ssh_host`, `list_ssh_hosts`): Their role is precisely to create the backend when it does not exist yet.
 */
data class InstanceBinding(
    val kind: InstanceKind,
    val capability: Capability,
)

object ToolRuntimeBindings {

    val byOption: Map<LocalToolOption, InstanceBinding> = mapOf(
        // shizuku_exec / root_exec - neither can run without binder.
        LocalToolOption.Shizuku to InstanceBinding(InstanceKind.SHIZUKU, Capability.SHELL_EXEC),
        // termux_run_command / session_* / transcribe_audio_file - all require RUN_COMMAND.
        LocalToolOption.Termux to InstanceBinding(InstanceKind.TERMUX, Capability.SHELL_EXEC),
        // ssh_exec / upload / download - it only makes sense if there is at least one available host.
        LocalToolOption.Ssh to InstanceBinding(InstanceKind.SSH, Capability.SHELL_EXEC),
        // Screenshot/Click/Gesture——Accessibility service is a hard prerequisite.
        LocalToolOption.ScreenAutomation to InstanceBinding(InstanceKind.APP_HOST, Capability.DEVICE_UI),
    )

    fun bindingFor(option: LocalToolOption): InstanceBinding? = byOption[option]
}
