package me.rerere.rikkalaw.ui.pages.chat

import androidx.compose.runtime.compositionLocalOf

/**
 * Batch 4 - Entrance to "Start the Mission With This".
 *
 * Use CompositionLocal instead of adding another parameter to `ChatMessage`: the message rendering chain is
 * ChatList -> ChatMessage -> ChatMessageActionsSheet, there are already about twenty callbacks in this chain, for one
 * Actions that only exist on the conversation page and have nothing to do with the message itself will completely drown the signature if it is passed through three layers.
 *
 * Value is null = currently not in an interface that supports "Start task from conversation" (such as preview/share rendering), the entrance is automatically hidden.
 * Instead of giving a button that doesn't respond when clicked.
 *
 * The parameter is the message body (plain text); the caller is responsible for pre-filling it into the creation table.
 */
val LocalMissionStarter = compositionLocalOf<((text: String) -> Unit)?> { null }
