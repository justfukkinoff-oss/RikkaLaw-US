package me.rerere.rikkalaw.data.ai.tools

/**
 * The process-level runtime value of the directory clipping gear.
 *
 * Same routine as [me.rerere.rikkalaw.data.preferences.TermuxRuntime]: write DataStore on the setting page,
 * `InstancePreferences` is synchronously seeded here during construction, and then follows the DataStore changes. so
 * [InstanceToolFilter] and `ToolSurfaceResolver` These non-pending call points do not need to hold the settings stream.
 * There is no need to stretch the signature in order to read an enumeration.
 */
object InstanceFilterRuntime {

    @Volatile
    var mode: InstanceFilterMode = InstanceToolFilter.DEFAULT_MODE
}
