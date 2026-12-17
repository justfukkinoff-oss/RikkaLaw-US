package me.rerere.rikkalaw.ui.context

import androidx.compose.runtime.compositionLocalOf
import me.rerere.rikkalaw.ui.hooks.CustomAsrState

val LocalASRState = compositionLocalOf<CustomAsrState> { error("Not provided yet") }

