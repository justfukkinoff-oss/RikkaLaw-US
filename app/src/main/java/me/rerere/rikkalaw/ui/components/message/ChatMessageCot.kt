package me.rerere.rikkalaw.ui.components.message

import androidx.compose.ui.util.fastForEachIndexed
import me.rerere.ai.ui.UIMessagePart

/**
 * Thinking step type for grouping Reasoning, Client Tool, ServerTool, and (optional) process narration Text.
 */
sealed interface ThinkingStep {
    data class ReasoningStep(
        val reasoning: UIMessagePart.Reasoning,
    ) : ThinkingStep

    data class ToolStep(
        val tool: UIMessagePart.Tool,
    ) : ThinkingStep

    data class ServerToolStep(
        val tool: UIMessagePart.ServerTool,
    ) : ThinkingStep

    /**
     * Process narration sandwiched between tool/think rounds.
     *
     * Only generated when [groupMessageParts] turns on [foldProcessNarration]: followed by
     * Ordinary Text in Reasoning/Tool/ServerTool is no longer split into text bubbles, but merged into the same thinking chain.
     * Avoid interspersing the "Show N more steps" card with the narration text.
     *
     * [index] is the subscript of the Text in the original parts, used for Compose key.
     */
    data class NarrationStep(
        val text: UIMessagePart.Text,
        val index: Int,
    ) : ThinkingStep
}

/**
 * Message part block type, used to maintain rendering order
 */
sealed interface MessagePartBlock {
    data class ThinkingBlock(val steps: List<ThinkingStep>) : MessagePartBlock
    data class ContentBlock(val part: UIMessagePart, val index: Int) : MessagePartBlock
}

/**
 * Group parts into ThinkingBlock and ContentBlock.
 *
 * Continuous Reasoning, Client Tool and ServerTool will be grouped into a ThinkingBlock;
 * Blank Text will be skipped and will not split a group of steps.
 *
 * @param foldProcessNarration is true, if a non-empty text is followed by a thinking/tools part,
 
 * The Text (the real answer) after the last round of thoughts/tools is still ContentBlock. with `rikkalaw.webview`
 * The Text is always used as a text card and does not enter the thinking chain.
 */
fun List<UIMessagePart>.groupMessageParts(
    foldProcessNarration: Boolean = false,
): List<MessagePartBlock> {
    val result = mutableListOf<MessagePartBlock>()
    var currentThinkingSteps = mutableListOf<ThinkingStep>()

    fun flushThinkingSteps() {
        if (currentThinkingSteps.isNotEmpty()) {
            result.add(MessagePartBlock.ThinkingBlock(currentThinkingSteps.toList()))
            currentThinkingSteps = mutableListOf()
        }
    }

    // When opening the folded narration, find the subscript of "Last Thoughts/Tools" in advance:
    // The ordinary Text before it is the process narration; the Text after it is the text answer.
    val lastThinkingIndex = if (foldProcessNarration) {
        indices.lastOrNull { idx ->
            when (this[idx]) {
                is UIMessagePart.Reasoning,
                is UIMessagePart.Tool,
                is UIMessagePart.ServerTool -> true
                else -> false
            }
        } ?: -1
    } else {
        -1
    }

    this.fastForEachIndexed { index, part ->
        when (part) {
            is UIMessagePart.Reasoning -> {
                currentThinkingSteps.add(ThinkingStep.ReasoningStep(part))
            }

            is UIMessagePart.Tool -> {
                currentThinkingSteps.add(ThinkingStep.ToolStep(part))
            }

            is UIMessagePart.ServerTool -> {
                currentThinkingSteps.add(ThinkingStep.ServerToolStep(part))
            }

            else -> {
                // Blank Text is not rendered and does not interrupt the current set of thinking steps (see isVisuallyBlank)
                if (part is UIMessagePart.Text && part.isVisuallyBlank()) return@fastForEachIndexed

                val foldAsNarration = foldProcessNarration &&
                    part is UIMessagePart.Text &&
                    index < lastThinkingIndex &&
                    part.metadata?.containsKey("rikkalaw.webview") != true &&
                    // The interrupt card (the mark Text converted into the user's interrupt when merging the rendering) must remain an independent block.
                    // Otherwise, it will be folded into the second half of the thinking chain, and the card will be gone.
                    part.metadata?.containsKey("rikkalaw.interjection") != true

                if (foldAsNarration) {
                    currentThinkingSteps.add(
                        ThinkingStep.NarrationStep(text = part, index = index),
                    )
                } else {
                    flushThinkingSteps()
                    result.add(MessagePartBlock.ContentBlock(part, index))
                }
            }
        }
    }
    flushThinkingSteps()
    return result
}

/**
 * Whether the inline output of workspace_shell should be closed.
 *
 * Keep expanding while this call is still the last step in the message, and the process of output growth is still going on.
 * Once the reasoning part or text part appears after it (the next thinking or output has begun), it is put away.
 * If it’s just another tool later, don’t accept it yet. Always false for non-shell tools.
 */
fun shellInlineOutputShouldCollapse(parts: List<UIMessagePart>, tool: UIMessagePart.Tool): Boolean {
    if (tool.toolName != "workspace_shell") return false
    val index = if (tool.toolCallId.isNotBlank()) {
        parts.indexOfFirst { it is UIMessagePart.Tool && it.toolCallId == tool.toolCallId }
    } else {
        parts.indexOfFirst { it === tool }
    }
    if (index < 0) return false
    return parts.drop(index + 1).any { part ->
        part is UIMessagePart.Reasoning || part is UIMessagePart.Text
    }
}
