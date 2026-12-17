package me.rerere.rikkalaw.ui.context

import androidx.compose.runtime.staticCompositionLocalOf
import me.rerere.rikkalaw.data.datastore.Settings

val LocalSettings = staticCompositionLocalOf<Settings> {
    error("No SettingsStore provided")
}
