package me.rerere.rikkalaw.ui.components.message.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.http.jsonObjectOrNull
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.ui.components.richtext.HighlightCodeBlock
import me.rerere.rikkalaw.ui.components.ui.FormItem
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.runtime.util.JsonInstantPretty
import me.rerere.rikkalaw.runtime.util.jsonPrimitiveOrNull

/**
 * The rendering context of the tool call, pre-parsing the tool input and participating in the output, avoiding repeated parsing by each renderer
 */
data class ToolUIContext(
    val tool: UIMessagePart.Tool,
    /** Tool input parameters (JSON parsing result of [UIMessagePart.Tool.input]) */
    val arguments: JsonElement,
    /** Outputs the JSON parsed by the text component, which is null when the tool is not executed. */
    val content: JsonElement?,
    /** Whether the tool call is being generated */
    val loading: Boolean,
    /**
     * What the model sees is the **shortened** result (the text is truncated if it exceeds the budget, and the full text falls in `/tool_outputs/`).
     *
     * Not a synonym for "output is very long": only true if the budget actually takes effect and body is replaced by head+tail.
     * The interface must speak out - otherwise the user will think the model has read the entire document, while it only sees the beginning and end.
     */
    val truncated: Boolean = false,
)

/**
 * The tool result is a truncated envelope reconstructed from `ToolResultEnvelope` of [me.rerere.rikkalaw.runtime].
 *
 * The key name is a cross-module contract (`ToolResultEnvelope.TRUNCATED_KEY`) and cannot be shared by `internal` constants, so the literal
 * falls here - both must be changed together. Note that `truncated` may be the string "true" (the form of the JSON text before it is parsed again),
 * So compare content instead of boolean.
 */
internal fun JsonElement?.isTruncationEnvelope(): Boolean =
    this?.jsonObjectOrNull?.get("truncated")?.jsonPrimitiveOrNull?.contentOrNull == "true"

/** Truncate a line of instructions in the envelope (where is the full text and how to read it) for use on the details page. */
internal fun JsonElement?.truncationNotice(): String? =
    this?.jsonObjectOrNull?.get("notice")?.jsonPrimitiveOrNull?.contentOrNull?.takeIf { it.isNotBlank() }

/**
 * UI renderer for a single tool
 *
 * After registering in [ToolUIRegistry], the corresponding tool calls in chat messages will be displayed using this renderer;
 * Unregistered tool fallback to default implementation of interface (generic title/icon + JSON details)
 */
interface ToolUIRenderer {
    /** The tool name corresponding to the renderer */
    val toolName: String

    /** Folding steps icon */
    fun icon(context: ToolUIContext): ImageVector = HugeIcons.Tools

    /** The title of the folding step */
    @Composable
    fun title(context: ToolUIContext): String =
        stringResource(R.string.chat_message_tool_call_generic, context.tool.toolName)

    /** Whether to display an inline summary when the step is expanded */
    fun hasSummary(context: ToolUIContext): Boolean = false

    /** Inline summary when steps are expanded */
    @Composable
    fun Summary(context: ToolUIContext) {
    }

    /** Details after clicking the step are rendered in BottomSheet */
    @Composable
    fun Preview(context: ToolUIContext, onDismissRequest: () -> Unit) {
        DefaultToolPreview(context = context)
    }
}

/** The default renderer used by unregistered tools, all behaviors come from the default implementation of [ToolUIRenderer] */
private object DefaultToolUIRenderer : ToolUIRenderer {
    override val toolName: String get() = ""
}

/**
 * Tool UI renderer registry, just register in [renderers] when customizing rendering for new tools
 */
object ToolUIRegistry {
    private val renderers: Map<String, ToolUIRenderer> = listOf(
        ContextCompactionToolUI,
        MemoryToolUI,
        SearchWebToolUI,
        ScrapeWebToolUI,
        GetTimeInfoToolUI,
        ClipboardToolUI,
        TextToSpeechToolUI,
        GetScreenTimeToolUI,
        CalendarQueryToolUI,
        CalendarCreateToolUI,
        UseSkillToolUI,
        RecentChatsToolUI,
        ConversationSearchToolUI,
        EditFileToolUI,
        ReadFileToolUI,
        WriteFileToolUI,
        ShellToolUI,
        RunJsToolUI,
        CreateCalendarEventToolUI,
        CreateContactToolUI,
        SendSmsIntentToolUI,
        SendEmailIntentToolUI,
        OpenWifiSettingsToolUI,
        ShowLocationOnMapToolUI,
    ).associateBy { it.toolName }

    /** Find the renderer corresponding to the tool, and return the default renderer if it is not registered. */
    fun resolve(toolName: String): ToolUIRenderer = renderers[toolName] ?: DefaultToolUIRenderer
}

internal fun JsonElement?.getStringContent(key: String): String? =
    this?.jsonObjectOrNull?.get(key)?.jsonPrimitiveOrNull?.contentOrNull

/**
 * Default tool details: Enter the JSON highlighting of the output
 *
 * @param headerActions Additional operation area on the right side of the title bar
 */
@Composable
fun DefaultToolPreview(
    context: ToolUIContext,
    headerActions: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight(0.8f)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.chat_message_tool_call_title),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
            headerActions?.invoke()
        }
        FormItem(
            label = {
                Text(stringResource(R.string.chat_message_tool_call_label, context.tool.toolName))
            }
        ) {
            HighlightCodeBlock(
                code = JsonInstantPretty.encodeToString(context.arguments),
                language = "json",
                style = TextStyle(fontSize = 10.sp, lineHeight = 12.sp)
            )
        }
        // Put the truncation description before the result: the user first knows "this is a preview" and then reads the content, so that the preview will not be regarded as the full text.
        context.content.truncationNotice()?.let { notice ->
            FormItem(
                label = {
                    Text(stringResource(R.string.chat_message_tool_call_result))
                }
            ) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (context.tool.output.isNotEmpty()) {
            FormItem(
                label = {
                    Text(stringResource(R.string.chat_message_tool_call_result))
                }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    context.tool.output.fastForEach { part ->
                        when (part) {
                            is UIMessagePart.Text -> HighlightCodeBlock(
                                code = runCatching {
                                    JsonInstantPretty.encodeToString(
                                        JsonInstant.parseToJsonElement(part.text)
                                    )
                                }.getOrElse { part.text },
                                language = "json",
                                style = TextStyle(fontSize = 10.sp, lineHeight = 12.sp)
                            )

                            is UIMessagePart.Image -> ToolResultImage(
                                url = part.url,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            else -> {}
                        }
                    }
                }
            }
        }
    }
}
