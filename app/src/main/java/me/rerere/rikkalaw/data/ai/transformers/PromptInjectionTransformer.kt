package me.rerere.rikkalaw.data.ai.transformers

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.InjectionPosition
import me.rerere.rikkalaw.data.model.PromptInjection
import me.rerere.rikkalaw.data.model.Lorebook
import me.rerere.rikkalaw.data.model.extractContextForMatching
import me.rerere.rikkalaw.data.model.isTriggered
import kotlin.uuid.Uuid

/**
 * Prompt word injection converter
 *
 * Prompt word injection based on ModeInjection and Lorebook associated with Assistant
 */
object PromptInjectionTransformer : InputMessageTransformer {
    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        return transformMessages(
            messages = messages,
            assistant = ctx.assistant,
            modeInjections = ctx.settings.modeInjections,
            lorebooks = ctx.settings.lorebooks,
            conversationModeInjectionIds = ctx.conversationModeInjectionIds,
            conversationLorebookIds = ctx.conversationLorebookIds,
        )
    }
}

/**
 * Core injection logic (testable pure function)
 */
internal fun transformMessages(
    messages: List<UIMessage>,
    assistant: Assistant,
    modeInjections: List<PromptInjection.ModeInjection>,
    lorebooks: List<Lorebook>,
    conversationModeInjectionIds: Set<Uuid> = emptySet(),
    conversationLorebookIds: Set<Uuid> = emptySet(),
): List<UIMessage> {
    // Collect everything that needs to be injected
    val injections = collectInjections(
        messages = messages,
        assistant = assistant,
        modeInjections = modeInjections,
        lorebooks = lorebooks,
        conversationModeInjectionIds = conversationModeInjectionIds,
        conversationLorebookIds = conversationLorebookIds,
    )

    if (injections.isEmpty()) {
        return messages
    }

    // Group by location and priority
    val byPosition = injections
        .sortedByDescending { it.priority }
        .groupBy { it.position }

    // application injection
    return applyInjections(messages, byPosition)
}

/**
 * Collect content that needs to be injected
 */
internal fun collectInjections(
    messages: List<UIMessage>,
    assistant: Assistant,
    modeInjections: List<PromptInjection.ModeInjection>,
    lorebooks: List<Lorebook>,
    conversationModeInjectionIds: Set<Uuid> = emptySet(),
    conversationLorebookIds: Set<Uuid> = emptySet(),
): List<PromptInjection> {
    val injections = mutableListOf<PromptInjection>()
    val effectiveModeInjectionIds = if (assistant.allowConversationPromptInjection) {
        conversationModeInjectionIds
    } else {
        assistant.modeInjectionIds
    }
    val effectiveLorebookIds = if (assistant.allowConversationPromptInjection) {
        conversationLorebookIds
    } else {
        assistant.lorebookIds
    }

    // 1. Get the associated ModeInjection
    modeInjections
        .filter { it.enabled && effectiveModeInjectionIds.contains(it.id) }
        .forEach { injections.add(it) }

    // 2. Get the RegexInjection triggered in the associated Lorebook
    val enabledLorebooks = lorebooks.filter {
        it.enabled && effectiveLorebookIds.contains(it.id)
    }
    if (enabledLorebooks.isNotEmpty()) {
        // Extract context for matching (only non-SYSTEM messages)
        val nonSystemMessages = messages.filter { it.role != MessageRole.SYSTEM }

        enabledLorebooks.forEach { lorebook ->
            lorebook.entries
                .filter { entry ->
                    val context = extractContextForMatching(nonSystemMessages, entry.scanDepth)
                    entry.isTriggered(context)
                }
                .forEach { injections.add(it) }
        }
    }

    return injections
}

/**
 * Apply injection into message list
 */
internal fun applyInjections(
    messages: List<UIMessage>,
    byPosition: Map<InjectionPosition, List<PromptInjection>>
): List<UIMessage> {
    val result = messages.toMutableList()

    // Find the index of the system message (usually the first one)
    val systemIndex = result.indexOfFirst { it.role == MessageRole.SYSTEM }

    // Handling BEFORE_SYSTEM_PROMPT and AFTER_SYSTEM_PROMPT
    if (systemIndex >= 0) {
        val beforeContent = byPosition[InjectionPosition.BEFORE_SYSTEM_PROMPT]
            ?.joinToString("\n") { it.content } ?: ""
        val afterContent = byPosition[InjectionPosition.AFTER_SYSTEM_PROMPT]
            ?.joinToString("\n") { it.content } ?: ""

        if (beforeContent.isNotEmpty() || afterContent.isNotEmpty()) {
            val systemMessage = result[systemIndex]
            // Preserve the system message's multi-part structure. The assistant builds it as
            // [stable, volatile] Text parts so OpenRouter prompt caching can anchor a
            // cache_control breakpoint on the stable block; collapsing everything into one
            // part (the old behaviour) busted that cache whenever any injection fired.
            // Prepend BEFORE content to the first text part, append AFTER content to the last.
            val parts = systemMessage.parts.toMutableList()
            val firstText = parts.indexOfFirst { it is UIMessagePart.Text }
            val lastText = parts.indexOfLast { it is UIMessagePart.Text }

            if (firstText < 0) {
                val combined = buildString {
                    if (beforeContent.isNotEmpty()) append(beforeContent)
                    if (afterContent.isNotEmpty()) {
                        if (isNotEmpty()) appendLine()
                        append(afterContent)
                    }
                }
                parts.add(0, UIMessagePart.Text(combined))
            } else {
                if (beforeContent.isNotEmpty()) {
                    val part = parts[firstText] as UIMessagePart.Text
                    parts[firstText] = part.copy(text = beforeContent + "\n" + part.text)
                }
                if (afterContent.isNotEmpty()) {
                    val part = parts[lastText] as UIMessagePart.Text
                    parts[lastText] = part.copy(text = part.text + "\n" + afterContent)
                }
            }

            result[systemIndex] = systemMessage.copy(parts = parts, isSynthetic = true)
        }
    } else {
        // When there is no system message, create a new system message
        val beforeContent = byPosition[InjectionPosition.BEFORE_SYSTEM_PROMPT]
            ?.joinToString("\n") { it.content } ?: ""
        val afterContent = byPosition[InjectionPosition.AFTER_SYSTEM_PROMPT]
            ?.joinToString("\n") { it.content } ?: ""

        val combinedContent = buildString {
            if (beforeContent.isNotEmpty()) {
                append(beforeContent)
            }
            if (afterContent.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                append(afterContent)
            }
        }

        if (combinedContent.isNotEmpty()) {
            result.add(0, UIMessage.system(combinedContent).copy(isSynthetic = true))
        }
    }

    // Handle TOP_OF_CHAT: Insert before first user message
    val topInjections = byPosition[InjectionPosition.TOP_OF_CHAT]
    if (!topInjections.isNullOrEmpty()) {
        // Recalculate the index (because system messages may have been inserted)
        var insertIndex = result.indexOfFirst { it.role == MessageRole.USER }
            .takeIf { it >= 0 } ?: result.size
        insertIndex = findSafeInsertIndex(result, insertIndex)
        createMergedInjectionMessages(topInjections).forEach { message ->
            result.add(insertIndex, message)
            insertIndex++
        }
    }

    // Handle BOTTOM_OF_CHAT: Insert before last message
    val bottomInjections = byPosition[InjectionPosition.BOTTOM_OF_CHAT]
    if (!bottomInjections.isNullOrEmpty()) {
        var insertIndex = (result.size - 1).coerceAtLeast(0)
        insertIndex = findSafeInsertIndex(result, insertIndex)
        createMergedInjectionMessages(bottomInjections).forEach { message ->
            result.add(insertIndex, message)
            insertIndex++
        }
    }

    // Processing AT_DEPTH: Insert at the specified depth (counting forward from the latest message)
    // Group by injectDepth, merge with the same depth, process from large to small by depth (to avoid index change issues)
    val atDepthInjections = byPosition[InjectionPosition.AT_DEPTH]
    if (!atDepthInjections.isNullOrEmpty()) {
        val byDepth = atDepthInjections.groupBy { it.injectDepth }
        byDepth.keys.sortedDescending().forEach { depth ->
            val injections = byDepth[depth] ?: return@forEach
            // Calculate the insertion position: result.size - depth, but make sure it is within the valid range
            // depth=1 means before the last message, depth=2 means before the penultimate message...
            var insertIndex = (result.size - depth.coerceAtLeast(1)).coerceIn(0, result.size)
            insertIndex = findSafeInsertIndex(result, insertIndex)
            createMergedInjectionMessages(injections).forEach { message ->
                result.add(insertIndex, message)
                insertIndex++
            }
        }
    }

    return result
}

/**
 * Combine injections of the same role into a message list
 * Merge the content after grouping by role and return the merged message list
 */
private fun createMergedInjectionMessages(injections: List<PromptInjection>): List<UIMessage> {
    return injections
        .groupBy { it.role }
        .map { (role, grouped) ->
            val mergedContent = grouped.joinToString("\n") { it.content }
            when (role) {
                MessageRole.ASSISTANT -> UIMessage.assistant(mergedContent)
                else -> UIMessage.user(mergedContent)
            }.copy(
                isSynthetic = true,
            )
        }
}

/**
 * Find a safe insertion location to avoid injecting between USER → ASSISTANT (including Tool)
 *
 * Some providers (like deepseek) require USER followed by ASSISTANT with tools,
 * Inserting messages between the two will cause errors or break the continuity of reasoning.
 */
internal fun findSafeInsertIndex(messages: List<UIMessage>, targetIndex: Int): Int {
    var index = targetIndex.coerceIn(0, messages.size)

    // Search forward until you find a safe location
    while (index > 0) {
        val prevMessage = messages.getOrNull(index - 1)
        val currentMessage = messages.getOrNull(index)

        // Cannot be inserted between USER → ASSISTANT (including Tool)
        val isPrevUser = prevMessage?.role == MessageRole.USER
        val isCurrentAssistantWithTools = currentMessage?.role == MessageRole.ASSISTANT
            && currentMessage.getTools().isNotEmpty()

        if (isPrevUser && isCurrentAssistantWithTools) {
            index--
        } else {
            break
        }
    }

    return index
}
