package me.rerere.rikkalaw.ui.components.message

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.core.content.FileProvider
import androidx.core.net.toFile
import androidx.core.net.toUri
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.MessageInterject
import me.rerere.ai.ui.ToolApprovalState
import dev.chrisbanes.haze.HazeState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessageAnnotation
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyUIMessage
import me.rerere.ai.ui.speaker
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.hugeicons.stroke.File02
import me.rerere.hugeicons.stroke.MusicNote03
import me.rerere.hugeicons.stroke.Video01
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.Screen
import me.rerere.rikkalaw.data.datastore.ToolCallStyle
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.AssistantAffectScope
import me.rerere.rikkalaw.data.model.AssistantBackgroundMode
import me.rerere.rikkalaw.data.model.MessageNode
import me.rerere.rikkalaw.data.usage.TurnFooter
import me.rerere.rikkalaw.data.model.replaceRegexes
import me.rerere.rikkalaw.ui.components.richtext.MarkdownBlock
import me.rerere.rikkalaw.ui.components.richtext.ZoomableAsyncImage
import me.rerere.rikkalaw.ui.components.richtext.buildMarkdownPreviewHtml
import me.rerere.rikkalaw.ui.components.webview.WebViewContentCache
import me.rerere.rikkalaw.ui.components.ui.ChainOfThought
import me.rerere.rikkalaw.ui.components.ui.Favicon
import me.rerere.rikkalaw.ui.context.LocalNavController
import me.rerere.rikkalaw.ui.modifier.shimmer
import me.rerere.rikkalaw.ui.context.LocalSettings
import me.rerere.rikkalaw.ui.pages.chat.PHOTO_TEXT_PLATE_ALPHA
import me.rerere.rikkalaw.ui.pages.chat.assistantTextNeedsPhotoPlate
import me.rerere.rikkalaw.ui.pages.chat.chatPhotoShown
import me.rerere.rikkalaw.ui.pages.chat.effectiveBackground
import me.rerere.rikkalaw.ui.theme.LocalChatFontFamily
import me.rerere.rikkalaw.ui.theme.LocalDarkMode
import me.rerere.rikkalaw.ui.theme.contentEnter
import me.rerere.rikkalaw.ui.theme.contentExit
import me.rerere.rikkalaw.ui.theme.rememberChatFontFamily
import me.rerere.rikkalaw.ui.theme.extendColors
import me.rerere.rikkalaw.runtime.util.JsonInstant
import me.rerere.rikkalaw.utils.openUrl
import me.rerere.rikkalaw.utils.urlDecode
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun ChatMessage(
    node: MessageNode,
    // Tolerant default: node.currentMessage throws when selectIndex is stale, and a default
    // argument is evaluated before the body runs, so the guard below could never catch it.
    displayMessage: UIMessage = node.messages.getOrNull(node.selectIndex)
        ?: node.messages.lastOrNull()
        ?: UIMessage.assistant(""),
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    // Whether a generation is running anywhere in this conversation, independent of
    // `loading` (which the caller narrows to this node being the last message) - see the
    // rerun-button gate in ChatMessageToolStep, which must not show while any generation
    // is in flight, not just one on this exact message.
    generationActive: Boolean = loading,
    model: Model? = null,
    assistant: Assistant? = null,
    lastMessage: Boolean = false,
    onFork: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onUpdate: (MessageNode) -> Unit,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onTranslate: ((UIMessage, Locale) -> Unit)? = null,
    onClearTranslation: (UIMessage) -> Unit = {},
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String, scope: me.rerere.rikkalaw.service.ChatService.ApprovalScope, toolName: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onRerunTool: (suspend (toolCallId: String) -> me.rerere.rikkalaw.service.ChatService.RerunToolResult)? = null,
    turnFooter: TurnFooter? = null,
    // Chat page haze state; the usage line blurs the wallpaper source under its pill.
    hazeState: HazeState? = null,
) {
    // node.selectIndex can be stale (e.g. after a branch/message was removed) or the
    // node can be empty; degrade to the last message, or render nothing, instead of
    // crashing with an IndexOutOfBoundsException.
    if (node.messages.isEmpty()) return
    val message = displayMessage
    val actionMessage = node.messages.getOrNull(node.selectIndex) ?: node.messages.last()
    val settings = LocalSettings.current.displaySetting
    // The messages written into the session by the App are still USER in the protocol (role does not change), and the identity is only expressed by origin.
    val isAppSpeaker = message.speaker.isApp
    val chatFontFamily = LocalChatFontFamily.current ?: rememberChatFontFamily(settings)
    val textStyle = LocalTextStyle.current.copy(
        fontSize = LocalTextStyle.current.fontSize * settings.fontSizeRatio,
        lineHeight = LocalTextStyle.current.lineHeight * settings.fontSizeRatio,
        fontFamily = chatFontFamily
    )
    var showActionsSheet by remember { mutableStateOf(false) }
    var showSelectCopySheet by remember { mutableStateOf(false) }
    // The action bar of historical messages is closed by default: more than a dozen messages on a screen each have a row of icons, and the level of the text will be eaten up by these buttons.
    // The last one is still open (it is something that has just been generated and will most likely need to be regenerated/copied). Click "⋮" to expand the rest.
    var actionsExpanded by rememberSaveable(node.id) { mutableStateOf(false) }
    val navController = LocalNavController.current
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = if (isAppSpeaker || message.role != MessageRole.USER) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (!message.parts.isEmptyUIMessage()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                ChatMessageAssistantAvatar(
                    message = message,
                    model = model,
                    assistant = assistant,
                    loading = loading,
                    modifier = Modifier.weight(1f)
                )
                ChatMessageAppAvatar(
                    message = message,
                    name = settings.appSpeakerName,
                    modifier = Modifier.weight(1f),
                )
                ChatMessageUserAvatar(
                    message = message,
                    avatar = settings.userAvatar,
                    nickname = settings.userNickname,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        ProvideTextStyle(textStyle) {
            val partsBlock: @Composable () -> Unit = {
                MessagePartsBlock(
                    assistant = assistant,
                    role = message.role,
                    parts = message.parts,
                    annotations = message.annotations,
                    loading = loading,
                    generationActive = generationActive,
                    model = model,
                    onToolApproval = onToolApproval,
                    onToolAnswer = onToolAnswer,
                    onRerunTool = onRerunTool,
                    appSpeaker = isAppSpeaker,
                    // App messages cannot be edited: clicking on it will jump to the editing state of user messages.
                    onUserMessageClick = if (message.role == MessageRole.USER && !isAppSpeaker) onEdit else null,
                )
            }
            if (isAppSpeaker && settings.showAppSpeaker) {
                AppSpeakerBubble { partsBlock() }
            } else {
                // Even after closing the "App Bubble", it still cannot degenerate into a user bubble (that is a lie to the author), only the decoration is removed.
                partsBlock()
            }

            message.translation?.let { translation ->
                CollapsibleTranslationText(
                    content = translation,
                    onClickCitation = {}
                )
            }
        }

        // Photo wallpaper behind this message (in-app dark mode picks the light / dark image):
        // the action row and the usage line then sit on a plate.
        val photoShown = chatPhotoShown(
            effectiveBackground(
                darkTheme = LocalDarkMode.current,
                background = assistant?.background,
                darkBackground = assistant?.darkBackground,
                lightBackground = assistant?.lightBackground,
                mode = assistant?.backgroundMode ?: AssistantBackgroundMode.AUTO,
            ),
            assistant?.useGradientBackground == true,
        )

        // Lot I — Interruption drop marks. Only say "when was it seen", not "has taken effect": the synthesized message will be in the next
        // It is drained just before the model is requested, so the UI has no way of knowing whether the model has read it.
        message.interject?.let { stage ->
            Text(
                text = stringResource(
                    when (stage) {
                        MessageInterject.NEXT_STEP -> R.string.chat_interject_next_step
                        MessageInterject.AFTER_TURN -> R.string.chat_interject_after_turn
                    }
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 4.dp),
            )
        }

        val hasContent = message.parts.isEmptyUIMessage().not()
        val showActions = if (lastMessage) !loading && hasContent else hasContent && actionsExpanded

        AnimatedVisibility(
            visible = showActions,
            enter = contentEnter(),
            exit = contentExit(),
        ) {
            Column(
                modifier = Modifier.animateContentSize()
            ) {
                ChatMessageActionButtons(
                    message = actionMessage,
                    onRegenerate = onRegenerate,
                    node = node,
                    onUpdate = onUpdate,
                    onOpenActionSheet = {
                        showActionsSheet = true
                    },
                    onTranslate = onTranslate,
                    onClearTranslation = onClearTranslation,
                    photoShown = photoShown,
                    hazeState = hazeState,
                )
            }
        }

        // "More" switch for historical messages: a 24dp dot matrix, aligned with the same side of the action bar.
        // It also hides itself on the last message - where the action bar is already expanded.
        if (!lastMessage && hasContent) {
            Surface(
                onClick = { actionsExpanded = !actionsExpanded },
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(24.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (actionsExpanded) {
                            HugeIcons.ArrowUp01
                        } else {
                            HugeIcons.MoreVertical
                        },
                        contentDescription = stringResource(
                            if (actionsExpanded) R.string.chat_message_collapse else R.string.chat_message_expand,
                        ),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }

        EditedFilesList(
            parts = message.parts,
            assistant = assistant,
        )

        ProvideTextStyle(textStyle) {
            ChatMessageNerdLine(
                message = message,
                turnFooter = turnFooter,
                photoShown = photoShown,
                hazeState = hazeState,
            )
        }

    }
    if (showActionsSheet) {
        ChatMessageActionsSheet(
            message = actionMessage,
            onEdit = onEdit,
            onDelete = onDelete,
            onShare = onShare,
            onFork = onFork,
            model = model,
            onSelectAndCopy = {
                showSelectCopySheet = true
            },
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onWebViewPreview = {
                val textContent = message.parts
                    .filterIsInstance<UIMessagePart.Text>()
                    .joinToString("\n\n") { it.text }
                    .trim()
                if (textContent.isNotBlank()) {
                    val htmlContent = buildMarkdownPreviewHtml(
                        context = context,
                        markdown = textContent,
                        colorScheme = colorScheme
                    )
                    val contentId = WebViewContentCache.store(context.cacheDir, htmlContent)
                    navController.navigate(Screen.WebView(contentId = contentId))
                }
            },
            onDismissRequest = {
                showActionsSheet = false
            },
            speakerIsApp = actionMessage.speaker.isApp,
        )
    }

    if (showSelectCopySheet) {
        ChatMessageCopySheet(
            message = message,
            onDismissRequest = {
                showSelectCopySheet = false
            }
        )
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun MessagePartsBlock(
    assistant: Assistant?,
    role: MessageRole,
    model: Model?,
    parts: List<UIMessagePart>,
    annotations: List<UIMessageAnnotation>,
    loading: Boolean,
    generationActive: Boolean = loading,
    onToolApproval: ((toolCallId: String, approved: Boolean, reason: String, scope: me.rerere.rikkalaw.service.ChatService.ApprovalScope, toolName: String) -> Unit)? = null,
    onToolAnswer: ((toolCallId: String, answer: String) -> Unit)? = null,
    onRerunTool: (suspend (toolCallId: String) -> me.rerere.rikkalaw.service.ChatService.RerunToolResult)? = null,
    onUserMessageClick: (() -> Unit)? = null,
    // What the App says: Follow the typesetting on the model side, but the bubbles are provided by the outer layer [AppSpeakerBubble] and no longer include user bubbles.
    appSpeaker: Boolean = false,
) {
    val context = LocalContext.current
    val contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)

    // Message output HapticFeedback
    val hapticFeedback = LocalHapticFeedback.current
    val settings = LocalSettings.current
    val partsState by rememberUpdatedState(parts)

    val handleClickCitation: (String) -> Unit = remember {
        handler@{ citationId ->
            partsState.forEach { part ->
                if (part is UIMessagePart.Tool && part.toolName == "search_web" && part.isExecuted) {
                    val outputText = part.output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
                    val items =
                        runCatching { JsonInstant.parseToJsonElement(outputText).jsonObject["items"]?.jsonArray }.getOrNull()
                            ?: return@forEach
                    items.forEach { item ->
                        val id = item.jsonObject["id"]?.jsonPrimitive?.content ?: return@forEach
                        val url = item.jsonObject["url"]?.jsonPrimitive?.content ?: return@forEach
                        if (citationId == id) {
                            context.openUrl(url)
                            return@handler
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(settings.displaySetting) {
        snapshotFlow { partsState }
            .debounce(50.milliseconds)
            .collect { parts ->
                if (parts.isNotEmpty() && loading && settings.displaySetting.enableMessageGenerationHapticEffect) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                }
            }
    }

    val foldProcessNarration = settings.displaySetting.foldProcessNarration
    val groupedParts = remember(parts, foldProcessNarration) {
        parts.groupMessageParts(foldProcessNarration = foldProcessNarration)
    }
    groupedParts.fastForEach { block ->
        when (block) {
            is MessagePartBlock.ThinkingBlock -> {
                if (block.steps.isNotEmpty()) {
                    val isReasoningOnlyBlock = block.steps.fastAll { it is ThinkingStep.ReasoningStep }
                    val toolCallStyle = settings.displaySetting.toolCallStyle
                    // Capsule drops the timeline only for a pure tool/server-tool group.
                    // Reasoning or process narration keeps the classic line and icon mask.
                    val capsuleToolOnly = toolCallStyle == ToolCallStyle.CAPSULE &&
                        block.steps.fastAll {
                            it is ThinkingStep.ToolStep || it is ThinkingStep.ServerToolStep
                        }
                    // Force-expand whenever any tool step is awaiting approval. Without
                    // this, on 3+ pending tool calls only the last 2 rows are visible
                    // and the first sits hidden behind the "show more" arrow — easy to
                    // miss when the agent is asking for the user's go-ahead.
                    val hasPendingApproval = block.steps.any {
                        it is ThinkingStep.ToolStep &&
                            it.tool.approvalState is ToolApprovalState.Pending
                    }
                    ChainOfThought(
                        // During streaming, the thinking chain grows longer every time a token comes, and animateContentSize is required for each frame.
                        // Re-measure and interpolate the height, and automatically follow the scrolling of the list to grab the same frame; the generation is completed,
                        // Resume animation after the content is stable.
                        modifier = if (loading) Modifier else Modifier.animateContentSize(),
                        steps = block.steps,
                        collapsedVisibleCount = thinkingStepsCollapsedVisibleCount(
                            setting = settings.displaySetting.thinkingStepsVisibleCount,
                            isStreamingTail = loading && block === groupedParts.lastOrNull(),
                        ),
                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                        forceExpanded = hasPendingApproval,
                        showTimeline = !capsuleToolOnly,
                        maskIcons = !capsuleToolOnly,
                        shape = RoundedCornerShape(if (capsuleToolOnly) 20.dp else 16.dp),
                        toolCallStyle = toolCallStyle,
                        compactSummary = if (hasPendingApproval) null else {
                            val latestStep = block.steps.last()
                            val latestLabel = when (latestStep) {
                                is ThinkingStep.ReasoningStep -> latestStep.reasoning.reasoning.trim().lineSequence().firstOrNull().orEmpty()
                                is ThinkingStep.ToolStep -> latestStep.tool.toolName
                                is ThinkingStep.ServerToolStep -> latestStep.tool.toolName
                                is ThinkingStep.NarrationStep -> latestStep.text.text.trim().lineSequence().firstOrNull().orEmpty()
                            }.ifBlank { "Working" }
                            stringResource(R.string.chain_of_thought_compact_summary, block.steps.size, latestLabel)
                        },
                        cardColors = CardDefaults.cardColors(
                            containerColor = if (capsuleToolOnly) {
                                MaterialTheme.colorScheme.surfaceContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }.copy(alpha = settings.displaySetting.bubbleOpacity),
                        ),
                    ) { step ->
                        when (step) {
                            is ThinkingStep.ReasoningStep -> {
                                key(step.reasoning.createdAt) {
                                    ChatMessageReasoningStep(
                                        reasoning = step.reasoning,
                                        model = model,
                                        assistant = assistant,
                                        collapsedAdaptiveWidth = isReasoningOnlyBlock,
                                    )
                                }
                            }

                            is ThinkingStep.ToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageToolStep(
                                        tool = step.tool,
                                        loading = loading && !step.tool.isExecuted,
                                        generationActive = generationActive,
                                        onToolApproval = onToolApproval,
                                        onToolAnswer = onToolAnswer,
                                        onRerunTool = onRerunTool,
                                        collapseInlineOutput = shellInlineOutputShouldCollapse(parts, step.tool),
                                    )
                                }
                            }

                            is ThinkingStep.ServerToolStep -> {
                                key(step.tool.toolCallId.ifBlank { step.hashCode().toString() }) {
                                    ChatMessageServerToolStep(tool = step.tool)
                                }
                            }

                            is ThinkingStep.NarrationStep -> {
                                key("narration-${step.index}") {
                                    ChatMessageNarrationStep(
                                        text = step.text,
                                        assistant = assistant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            is MessagePartBlock.ContentBlock -> key(block.index) {
                when (val part = block.part) {
                    is UIMessagePart.Text -> {
                        // A Text part may carry a `rikkalaw.webview` metadata block
                        // emitted by a JS skill. When present we render a tap-to-open
                        // card that routes into BrowserActivity instead of the standard
                        // markdown ("browser as the viewer"). The card returns true on
                        // render so we skip the markdown branch. Only consider for
                        // non-user messages: user messages don't carry this metadata.
                        val renderedAsWebviewCard =
                            role != MessageRole.USER && SkillWebviewCardOrNull(part)
                        // Interjection card: merged rendering (AutoCompactionMessageGroup) converts the user's interruption into
                         // The Text part marked with `rikkalaw.interjection` is drawn as an inline card here.
                        // Let the two assistant paragraphs before and after visually be the same continuous message.
                        val renderedAsInterjection =
                            !renderedAsWebviewCard && role != MessageRole.USER && InterjectionCard(part)
                        val textContent = @Composable {
                            if (role == MessageRole.USER && !appSpeaker) {
                                // Long pasted prompts collapse to a preview. The chevron
                                // expands in place; tapping the bubble still edits.
                                UserMessageBubble(
                                    text = part.text.replaceRegexes(
                                        assistant = assistant,
                                        scope = AssistantAffectScope.USER,
                                        visual = true,
                                    ),
                                    bubbleColor = MaterialTheme.colorScheme.primaryContainer.copy(
                                        alpha = settings.displaySetting.bubbleOpacity,
                                    ),
                                    onClick = { onUserMessageClick?.invoke() },
                                    onClickCitation = handleClickCitation,
                                )
                            } else {
                                // Light theme no longer fogs the photo, so bare onSurface text
                                // would sit on the picture. A plate stands in for the veil.
                                // A user-enabled bubble already is that plate.
                                val onPhoto = assistantTextNeedsPhotoPlate(
                                    darkTheme = LocalDarkMode.current,
                                    photoShown = chatPhotoShown(
                                        effectiveBackground(
                                            darkTheme = LocalDarkMode.current,
                                            background = assistant?.background,
                                            darkBackground = assistant?.darkBackground,
                                            lightBackground = assistant?.lightBackground,
                                            mode = assistant?.backgroundMode ?: AssistantBackgroundMode.AUTO,
                                        ),
                                        assistant?.useGradientBackground == true,
                                    ),
                                    showAssistantBubble = settings.displaySetting.showAssistantBubble,
                                )
                                if (!appSpeaker && (settings.displaySetting.showAssistantBubble || onPhoto)) {
                                    Surface(
                                        // Turn off the height animation during streaming: each token of the content is growing,
                                        // Each frame of the animation must be remeasured + interpolated, and automatically follow the scrolling frame grab.
                                        modifier = if (loading) Modifier else Modifier.animateContentSize(),
                                        // Mirrored with User Bubble: Tightened corner toward lower left (speaker on left).
                                        shape = RoundedCornerShape(
                                            topStart = 18.dp,
                                            topEnd = 18.dp,
                                            bottomEnd = 18.dp,
                                            bottomStart = 6.dp,
                                        ),
                                        color = if (settings.displaySetting.showAssistantBubble) {
                                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                                alpha = settings.displaySetting.bubbleOpacity,
                                            )
                                        } else {
                                            MaterialTheme.colorScheme.surface.copy(alpha = PHOTO_TEXT_PLATE_ALPHA)
                                        },
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                            MarkdownBlock(
                                                content = part.text.replaceRegexes(
                                                    assistant = assistant,
                                                    scope = AssistantAffectScope.ASSISTANT,
                                                    visual = true,
                                                ),
                                                onClickCitation = handleClickCitation,
                                            )
                                        }
                                    }
                                } else {
                                    MarkdownBlock(
                                        content = part.text.replaceRegexes(
                                            assistant = assistant,
                                            scope = AssistantAffectScope.ASSISTANT,
                                            visual = true,
                                        ),
                                        onClickCitation = handleClickCitation,
                                        // Same as above: No height animation is performed during streaming, and it will be restored after the end.
                                        modifier = if (loading) Modifier else Modifier.animateContentSize()
                                    )
                                }
                            }
                        }

                        // SelectionContainer will prioritize drag gestures as text selection in LazyColumn.
                        // As a result, the message body cannot scroll with the list, and will compete with the horizontal scrolling of the table for pointer events.
                        // Text copying is still provided by the message action menu; the body must hand dragging to the outer list/table.
                        if (!renderedAsWebviewCard && !renderedAsInterjection) {
                            textContent()
                        }
                    }

                    is UIMessagePart.Video -> {
                        Surface(
                            tonalElevation = 2.dp,
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW)
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.data = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    part.url.toUri().toFile()
                                )
                                val chooserIndent = Intent.createChooser(intent, null)
                                context.startActivity(chooserIndent)
                            },
                            modifier = Modifier,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Box(modifier = Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                                Icon(HugeIcons.Video01, null)
                            }
                        }
                    }

                    is UIMessagePart.Audio -> {
                        Surface(
                            tonalElevation = 2.dp,
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW)
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.data = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    part.url.toUri().toFile()
                                )
                                val chooserIndent = Intent.createChooser(intent, null)
                                context.startActivity(chooserIndent)
                            },
                            modifier = Modifier,
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.MusicNote03,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    is UIMessagePart.Image -> {
                        val isImageLoading =
                            part.url.isBlank() || part.url.matches(Regex("^data:image/[^;]*;base64,\\s*$"))
                        if (isImageLoading) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .shimmer(isLoading = true)
                            )
                        } else {
                            ZoomableAsyncImage(
                                model = part.url,
                                contentDescription = null,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.medium)
                                    .height(72.dp)
                            )
                        }
                    }

                    is UIMessagePart.Document -> {
                        Surface(
                            tonalElevation = 2.dp,
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW)
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                intent.data = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    part.url.toUri().toFile()
                                )
                                val chooserIndent = Intent.createChooser(intent, null)
                                context.startActivity(chooserIndent)
                            },
                            modifier = Modifier,
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.labelSmall) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    when (part.mime) {
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.docx),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        "application/pdf" -> {
                                            Icon(
                                                painter = painterResource(R.drawable.pdf),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        else -> {
                                            Icon(
                                                imageVector = HugeIcons.File02,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = part.fileName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 200.dp)
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        // Skip unknown part types (e.g., deprecated ToolCall, ToolResult, Search)
                    }
                }
            }
        }
    }

    // Annotations (always rendered at the end)
    if (annotations.isNotEmpty()) {
        Column(
            modifier = Modifier.animateContentSize(),
        ) {
            var expand by remember { mutableStateOf(false) }
            if (expand) {
                ProvideTextStyle(
                    MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.extendColors.gray8.copy(alpha = 0.65f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .drawWithContent {
                                drawContent()
                                drawRoundRect(
                                    color = contentColor.copy(alpha = 0.2f),
                                    size = Size(width = 10f, height = size.height),
                                )
                            }
                            .padding(start = 16.dp)
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        annotations.fastForEachIndexed { index, annotation ->
                            when (annotation) {
                                is UIMessageAnnotation.UrlCitation -> {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Favicon(annotation.url, modifier = Modifier.size(20.dp))
                                        Text(
                                            text = buildAnnotatedString {
                                                append("${index + 1}. ")
                                                withLink(LinkAnnotation.Url(annotation.url)) {
                                                    append(annotation.title.urlDecode())
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            TextButton(
                onClick = {
                    expand = !expand
                }
            ) {
                Text(stringResource(R.string.citations_count, annotations.size))
            }
        }
    }
}

@Composable
private fun UserMessageBubble(
    text: String,
    bubbleColor: Color,
    onClick: () -> Unit,
    onClickCitation: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showToggle by remember(text) { mutableStateOf(UserMessageCollapse.likelyOverflows(text)) }
    val limitPx = with(LocalDensity.current) { UserMessageCollapse.LIMIT_DP.dp.roundToPx() }
    val collapsed = showToggle && !expanded
    Surface(
        modifier = Modifier.animateContentSize(),
        // Asymmetrical Corners: Tighten the corner towards the speaker (6dp), the rest of the triangle is 18dp.
        // Previously, the four corners were all 16dp, and a dozen bubbles lined up on the top and bottom of the screen looked like a row of capsules, making it impossible to tell who was talking;
        // The tightened corner is a "tail" that doesn't take up space.
        shape = RoundedCornerShape(
            topStart = 18.dp,
            topEnd = 18.dp,
            bottomEnd = 6.dp,
            bottomStart = 18.dp,
        ),
        color = bubbleColor,
        // The user bubble is the only message block with a background color. It is "pinned" to the paper with a very light stroke:
        // The primaryContainer is only slightly darker than the background in light themes and will appear gray without borders.
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        ),
        onClick = onClick,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Box(
                modifier = Modifier
                    .clipToBounds()
                    .then(
                        if (collapsed) {
                            Modifier
                                // Offscreen, or DstIn punches through the bubble color.
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val fade = 28.dp.toPx()
                                    if (size.height > fade) {
                                        val stop = (size.height - fade) / size.height
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0f to Color.Black,
                                                stop to Color.Black,
                                                1f to Color.Transparent,
                                            ),
                                            blendMode = BlendMode.DstIn,
                                        )
                                    }
                                }
                        } else {
                            Modifier
                        }
                    )
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            constraints.copy(maxHeight = Constraints.Infinity),
                        )
                        val decision = UserMessageCollapse.layout(
                            fullHeightPx = placeable.height,
                            limitPx = limitPx,
                            expanded = expanded,
                        )
                        if (showToggle != decision.showToggle) showToggle = decision.showToggle
                        layout(placeable.width, decision.heightPx) {
                            placeable.place(0, 0)
                        }
                    },
            ) {
                MarkdownBlock(
                    content = text,
                    onClickCitation = onClickCitation,
                )
            }
            if (showToggle) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Surface(
                        onClick = { expanded = !expanded },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        ),
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                                contentDescription = stringResource(
                                    if (expanded) R.string.chat_message_collapse else R.string.chat_message_expand,
                                ),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * App bubble (third level, only appears in the third level): tertiary container color + 3dp solid vertical bar on the left +
 * Asymmetrical rounded corners (top left corner tightened, remaining 16dp).
 *
 * Use `tertiary` solid for vertical bars instead of drawing a thin line with container color: in light theme, the container color is almost the same as the background color.
 * Thin lines are invisible (lessons from the M100).
 */
@Composable
private fun AppSpeakerBubble(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val bubbleOpacity = LocalSettings.current.displaySetting.bubbleOpacity
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .animateContentSize(),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                .background(MaterialTheme.colorScheme.tertiary),
        )
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = bubbleOpacity),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                content()
            }
        }
    }
}

/**
 * Interjection card: merge rendering ([me.rerere.rikkalaw.ui.pages.chat.groupAutomaticCompactionMessages]
 * When the interrupt sandwich is combined into a group), the user's interrupt is converted into a Text part marked with `rikkalaw.interjection`.
 * Here it is drawn as a small card embedded in the assistant message - the two paragraphs before and after are visually the same continuous message,
 * The interjection itself is visible as an indented quotation. Returns false when there is no markup and the caller falls back to standard markdown rendering.
 */
@Composable
internal fun InterjectionCard(
    part: UIMessagePart.Text,
    modifier: Modifier = Modifier,
): Boolean {
    if (part.metadata?.get("rikkalaw.interjection")?.jsonPrimitive?.booleanOrNull != true) return false
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_interjection_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = part.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
    return true
}
