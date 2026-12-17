package me.rerere.rikkalaw.runtime

import me.rerere.ai.ui.MessageInterject
import me.rerere.ai.ui.UIMessagePart

/**
 * Batch I — Pure rules for global stewards.
 *
 * The interjection delivery link itself is in the runtime ([me.rerere.rikkalaw.runtime.tools.ConversationInjections]
 * Queued → GenerationLoop is emptied before each model request), this object only answers three questions that can be separated from Android testing:
 *
 * 1. [plainTextOf]: Can this input be used as an interruption? (Only plain text is acceptable; messages with pictures/files have complex semantics,
 * Continue to queue and wait until this round is over before processing. )
 * 2. [canInterject]: Is there any place to interrupt now? (Session exists + is generating + has text. Task session is no longer required:
 * The user's request for interrupting directions in normal conversations is the same as in tasks. )
 * 3. [injectionText]: The synthetic prompt word given to the model - the task conversation uses the original wording, and the normal conversation uses a different wording.
 * And it must be stated clearly that "this and the user message just dropped in the record are the same thing", otherwise the model will regard the same sentence as
 * Two independent requirements.
 *
 * [stage] determines what to write in that line of markup on the UI. Err on the conservative side: only if the current round is determined and there is a next model request
 * (Task wheel/there are still unfinished tool executions), it says "take effect in the next step", in other cases, it says "take effect after the end of this round",
 * Because they will be queued until the user's next message before draining. Never show "effective" - ​​that's a lie.
 */
object InterjectPolicy {

    /**
     * Take out the plain text that can be interjected from the input content; return null if it is not plain text (including pictures/files/audio, etc.) or is empty.
     * Multiple Text parts are spliced ​​in sequence using newlines (the attachments of the input box will be put into `messageContent`, where only the text remains).
     */
    fun plainTextOf(parts: List<UIMessagePart>): String? {
        if (parts.isEmpty()) return null
        if (parts.any { it !is UIMessagePart.Text }) return null
        val text = parts
            .filterIsInstance<UIMessagePart.Text>()
            .joinToString("\n") { it.text }
            .trim()
        return text.ifEmpty { null }
    }

    /** All prerequisites for interrupting: there is a conversation, it is being generated, and there is text. */
    fun canInterject(hasSession: Boolean, isGenerating: Boolean, plainText: String?): Boolean =
        hasSession && isGenerating && !plainText.isNullOrBlank()

    /**
     
     *
     * When [inMission] is true, the original "effective immediately" version of the task session is used; a shorter version is used for ordinary sessions.
     * The last sentence is the key: there will be an original text (`answer = false`) in the transcript at the same time, and the model cannot treat it as two requirements.
     */
    fun injectionText(text: String, inMission: Boolean): String {
        val trimmed = text.trim()
        return if (inMission) {
            buildString {
                appendLine("[User interrupts · Effective immediately] The user added instructions during your execution of this round of tasks:")
                appendLine(trimmed)
                appendLine("Follow this direction from the next step; don't redo what you've already completed and is still valid.")
                appendLine("(This command has been recorded in the session and remains effective after the current round.)")
            }.trimEnd()
        } else {
            buildString {
                appendLine("[User Interjection] User added/corrected during your generation process:")
                appendLine(trimmed)
                appendLine("Make this adjustment from the next step; do not repeat what has been explained clearly.")
                appendLine("(This is the same thing as the user message that just appeared in the record, not a new request.)")
            }.trimEnd()
        }
    }

    /**
     * The level of the UI mark (**not** "validated").
     *
     * - Task round: A round of tasks will continue to initiate model requests before `mission_report`, and the next step is almost inevitable.
     * - There is an unfinished tool execution: there must be another model request after the tool results are returned.
     * - The rest (plain text answers to normal conversations): the model may no longer be requested this round, and interjections will have to wait until the user's next message,
     * So we can only promise "it will take effect after the end of this round".
     */
    fun stage(inMission: Boolean, hasUnfinishedToolWork: Boolean): MessageInterject =
        if (inMission || hasUnfinishedToolWork) MessageInterject.NEXT_STEP
        else MessageInterject.AFTER_TURN
}
