package me.rerere.rikkalaw.ui.context

import androidx.compose.runtime.compositionLocalOf
import me.rerere.rikkalaw.ui.hooks.CustomTtsState

val LocalTTSState = compositionLocalOf<CustomTtsState> { error("Not provided yet") }
