package me.rerere.rikkalaw.data.ai.transformers

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkalaw.runtime.ContextBudgetPlanner
import me.rerere.rikkalaw.data.datastore.getEffectiveContextLength

/**
 * Contextual budget reminder injection converter
 *
 * When the estimated context value of this request reaches the reminder threshold configured by the assistant, a synthetic message is injected before the last user message.
 * `<context_reminder>`, let the model know that the context is almost full, so it can judge whether to call `compact_context`
 * Active compression.
 *
 * For the injection method, refer to [TimeReminderTransformer] (synthesized user message). Only if the assistant is enabled `compact_context`
 * Valid for tools (`Assistant.enableCompactContextTool`) - the reminder has no meaning when there are no tools to adjust.
 *
 * The threshold is `Assistant.contextBudgetReminderPercent` **per assistant** (as a percentage of the **valid model window**, default
 *70%). It is deliberately **lower** than the default threshold for automatic compression (80%): the alert must arrive before the client's forced compression before the model has a chance
 * Decide whether compression is needed; otherwise, the client will preemptively compress under the same threshold, and the reminder will become a redundant action.
 *
 * The window is taken from `Settings.getEffectiveContextLength` (the same parser as automatic compression and compressed input budget), because it is
 * The only source of truth for the "Model Window": metadata published by the service provider (OpenRouter `context_length` / Gemini
 * `inputTokenLimit`), the token upper limit explicitly declared by the user, and the static `ModelRegistry` entry, in order. window remains
 * Don't inject when it's completely unknown - guessing a window will make the reminder appear at the wrong time.
 */
object ContextBudgetReminderTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        if (!ctx.assistant.enableCompactContextTool) return messages
        // The window comes from the same resolver the automatic compactor uses, so the reminder
        // always fires before the client-side compaction that is supposed to be its fallback.
        val contextLength = ctx.settings.getEffectiveContextLength(ctx.model) ?: return messages
        val reminder = buildContextBudgetReminder(
            messages = messages,
            contextLength = contextLength,
            reminderPercent = ctx.assistant.contextBudgetReminderPercent,
        ) ?: return messages
        return injectContextReminder(messages, reminder)
    }
}

/**
 * Pure function: Estimate the context occupation of [messages], and return the reminder text when the threshold is reached, otherwise return null.
 * Extracted for unit testing, no dependency on Android/Compose.
 */
internal fun buildContextBudgetReminder(
    messages: List<UIMessage>,
    contextLength: Int,
    reminderPercent: Int,
): String? {
    val plan = ContextBudgetPlanner.plan(
        messages = messages,
        contextLength = contextLength,
        thresholdPercent = reminderPercent,
    )
    if (!plan.shouldCompact) return null
    val percent = (plan.estimatedInputTokens.toLong() * 100L / contextLength).coerceIn(0L, 100L)
    return buildString {
        append("<context_reminder>")
        append("Context budget: ~")
        append(plan.estimatedInputTokens)
        append(" / ")
        append(contextLength)
        append(" tokens (")
        append(percent)
        append("%) used, at or above the configured reminder threshold (~")
        append(plan.triggerTokens)
        append(" tokens). ")
        append("If you no longer need the exact wording of earlier turns, consider calling ")
        append("compact_context to shrink the context; otherwise continue, but keep replies concise.")
        append("</context_reminder>")
    }
}

/**
 * Pure function: Insert a synthetic reminder message before the last user message (consistent with the injection method of [TimeReminderTransformer]).
 * Appended to the end when there are no user messages.
 */
internal fun injectContextReminder(messages: List<UIMessage>, reminder: String): List<UIMessage> {
    val reminderMessage = UIMessage.user(reminder).copy(isSynthetic = true)
    val lastUserIndex = messages.indexOfLast { it.role == MessageRole.USER }
    if (lastUserIndex < 0) return messages + reminderMessage
    return messages.toMutableList().apply { add(lastUserIndex, reminderMessage) }
}
