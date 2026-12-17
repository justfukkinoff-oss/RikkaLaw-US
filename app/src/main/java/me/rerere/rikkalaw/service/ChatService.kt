package me.rerere.rikkalaw.service

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.MessageInterject
import me.rerere.ai.ui.MessageOrigin
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.canResumeToolExecution
import me.rerere.ai.ui.finishPendingTools
import me.rerere.ai.ui.finishReasoning
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.ai.ui.limitContext
import me.rerere.common.android.Logging
import me.rerere.rikkalaw.AppScope
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import me.rerere.rikkalaw.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkalaw.CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkalaw.RouteActivity
import me.rerere.rikkalaw.utils.cancelNotification
import me.rerere.rikkalaw.utils.sendNotification
import me.rerere.rikkalaw.R
import me.rerere.rikkalaw.data.ai.AssistantResolver
import me.rerere.rikkalaw.data.vector.MemoryIndexCoordinator
import me.rerere.rikkalaw.runtime.AutomationRecorder
import me.rerere.rikkalaw.runtime.CompactionDiagnostics
import me.rerere.rikkalaw.runtime.CompactionEvent
import me.rerere.rikkalaw.runtime.CompactionStatus
import me.rerere.rikkalaw.runtime.CompactionTrigger
import me.rerere.rikkalaw.data.ai.toLoopAssistant
import me.rerere.rikkalaw.data.ai.toLoopMemory
import me.rerere.rikkalaw.data.ai.toLoopSettings
import me.rerere.rikkalaw.data.ai.tools.AppPlaybookFile
import me.rerere.rikkalaw.data.ai.tools.HeadlessConversations
import me.rerere.rikkalaw.data.ai.tools.AppPlaybookRules
import me.rerere.rikkalaw.runtime.GenerationChunk
import me.rerere.rikkalaw.runtime.InterjectPolicy
import me.rerere.rikkalaw.runtime.GenerationLoop
import me.rerere.rikkalaw.runtime.LoopFact
import me.rerere.rikkalaw.data.ai.ModelRouter
import me.rerere.rikkalaw.data.ai.FactExtractor
import me.rerere.rikkalaw.runtime.ContextBudgetPlanner
import me.rerere.rikkalaw.runtime.ContextCompactionPlanner
import me.rerere.rikkalaw.data.ai.ContextCompactionPresentation
import me.rerere.rikkalaw.data.ai.CompactedMessageView
import me.rerere.rikkalaw.data.ai.ContextCompactionView
import me.rerere.rikkalaw.data.ai.ToolSurfaceResolver
import me.rerere.rikkalaw.data.ai.TranslationHandler
import me.rerere.rikkalaw.data.ai.mcp.McpManager
import me.rerere.rikkalaw.data.ai.tools.TOOL_CATALOG_MAX_SUMMARY_CHARS
import me.rerere.rikkalaw.data.ai.tools.ToolActivationState
import me.rerere.rikkalaw.data.ai.tools.ToolCatalog
import me.rerere.rikkalaw.data.ai.tools.ToolCatalogEntry
import me.rerere.rikkalaw.data.ai.tools.ToolCatalogSource
import me.rerere.rikkalaw.data.ai.tools.ToolRankFusion
import me.rerere.rikkalaw.data.ai.tools.LocalToolGates
import me.rerere.rikkalaw.data.ai.tools.LocalToolPalette
import me.rerere.rikkalaw.data.ai.tools.RIKKALAW_GUIDE_TOOL_NAME
import me.rerere.rikkalaw.data.ai.tools.rikkalawGuideTool
import me.rerere.rikkalaw.data.ai.tools.buildMissionReportTool
import me.rerere.rikkalaw.data.ai.tools.buildToolCatalogTools
import me.rerere.rikkalaw.data.ai.tools.ToolSearchAnswer
import me.rerere.rikkalaw.data.ai.tools.ChatToolFactory
import me.rerere.rikkalaw.data.ai.tools.InvalidMcpServerNamesException
import me.rerere.rikkalaw.data.ai.tools.LocalTools
import me.rerere.rikkalaw.data.ai.tools.createSearchTools
import me.rerere.rikkalaw.data.ai.tools.createSkillTools
import me.rerere.rikkalaw.data.datastore.SkillGroupRules
import me.rerere.rikkalaw.data.ai.tools.CompactionToolResult
import me.rerere.rikkalaw.data.ai.tools.buildCompactionTools
import me.rerere.rikkalaw.runtime.tools.buildMemoryLookupTool
import me.rerere.rikkalaw.data.ai.tools.createWorkspaceToolsForTurn
import me.rerere.rikkalaw.data.ai.tools.buildColdMemoryTools
import me.rerere.rikkalaw.data.ai.tools.buildKnowledgeImportTools

import me.rerere.rikkalaw.runtime.tools.buildToolOutputReadTool
import me.rerere.rikkalaw.runtime.tools.ToolOutputRules
import me.rerere.rikkalaw.data.ai.tools.buildLibrarySearchTool
import me.rerere.rikkalaw.data.ai.tools.createConversationTools
import me.rerere.rikkalaw.data.ai.tools.createMissionDispatchTools
import me.rerere.rikkalaw.data.ai.tools.createMissionCreateTool
import me.rerere.rikkalaw.data.ai.tools.buildMemorySearchTool
import me.rerere.rikkalaw.data.ai.tools.ColdMemoryDoc
import me.rerere.rikkalaw.data.ai.tools.ColdMemoryRules
import me.rerere.rikkalaw.data.ai.tools.ColdMemoryWriteResult
import me.rerere.rikkalaw.data.ai.tools.KbSourceFile
import me.rerere.rikkalaw.data.ai.tools.shouldUseExternalWebSearch
import me.rerere.rikkalaw.data.preferences.isWorkspaceToolName
import me.rerere.rikkalaw.data.files.FileFolders
import me.rerere.rikkalaw.data.files.SkillManager
import me.rerere.rikkalaw.data.ai.transformers.Base64ImageToLocalFileTransformer
import me.rerere.rikkalaw.data.ai.transformers.ContextBudgetReminderTransformer
import me.rerere.rikkalaw.data.ai.transformers.DocumentAsPromptTransformer
import me.rerere.rikkalaw.data.ai.transformers.OcrTransformer
import me.rerere.rikkalaw.data.ai.transformers.PlaceholderTransformer
import me.rerere.rikkalaw.data.ai.transformers.PromptInjectionTransformer
import me.rerere.rikkalaw.data.ai.transformers.RegexOutputTransformer
import me.rerere.rikkalaw.data.ai.transformers.TemplateTransformer
import me.rerere.rikkalaw.data.ai.transformers.ThinkTagTransformer
import me.rerere.rikkalaw.data.ai.transformers.TimeReminderTransformer
import me.rerere.rikkalaw.data.ai.transformers.onGenerationFinish
import me.rerere.rikkalaw.data.ai.transformers.transforms
import me.rerere.rikkalaw.data.ai.transformers.visualTransforms
import me.rerere.rikkalaw.data.ai.transformers.WorkspaceReminderTransformer
import me.rerere.rikkalaw.data.event.AppEvent
import me.rerere.rikkalaw.data.event.AppEventBus
import me.rerere.rikkalaw.data.datastore.SettingsStore
import me.rerere.rikkalaw.data.datastore.Settings
import me.rerere.rikkalaw.data.datastore.AutoCompactionThresholdMode
import me.rerere.rikkalaw.data.datastore.DEFAULT_AUTO_MODEL_ID
import me.rerere.rikkalaw.data.datastore.findModelById
import me.rerere.rikkalaw.runtime.findProvider
import me.rerere.rikkalaw.data.datastore.getContextCompactionTargetTokens
import me.rerere.rikkalaw.data.datastore.getCurrentAssistant
import me.rerere.rikkalaw.data.datastore.getCurrentChatModel
import me.rerere.rikkalaw.data.datastore.getEffectiveContextLength
import me.rerere.rikkalaw.data.datastore.resolveChatModel
import me.rerere.rikkalaw.data.files.FilesManager
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.model.Conversation
import me.rerere.rikkalaw.data.model.ConversationCompaction
import me.rerere.rikkalaw.data.model.MessageNode
import me.rerere.rikkalaw.data.model.AssistantAffectScope
import me.rerere.rikkalaw.data.model.localFileUrls
import me.rerere.rikkalaw.data.model.replaceRegexes
import me.rerere.rikkalaw.data.model.toMessageNode
import me.rerere.rikkalaw.data.repository.ConversationRepository
import me.rerere.rikkalaw.data.repository.FolderRepository
import me.rerere.rikkalaw.data.repository.MemoryInjection
import me.rerere.rikkalaw.data.repository.FactInjection
import me.rerere.rikkalaw.data.repository.MemoryFactRepository
import me.rerere.rikkalaw.data.repository.MemoryLookupService
import me.rerere.rikkalaw.data.repository.MemoryRepository
import me.rerere.rikkalaw.data.repository.WorkspaceRepository
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceStorageArea
import me.rerere.rikkalaw.web.BadRequestException
import me.rerere.rikkalaw.web.NotFoundException
import me.rerere.rikkalaw.utils.applyPlaceholders
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.uuid.Uuid
import me.rerere.rikkalaw.runtime.usage.UsageCallContext
import me.rerere.rikkalaw.runtime.tools.ConversationInjections
import me.rerere.rikkalaw.service.mission.MissionSessions
import me.rerere.rikkalaw.runtime.usage.UsagePurpose

private const val TAG = "ChatService"
private const val MAX_RETAINED_ERRORS = 50
private const val COMPACTION_REQUEST_TIMEOUT_MS = 3 * 60_000L
private const val COMPACTION_TOTAL_TIMEOUT_MS = 8 * 60_000L

/** Fact extraction runs after the compaction is stored; this only bounds a hung provider. */
private const val FACT_EXTRACTION_TIMEOUT_MS = 3 * 60_000L
private const val COMPACTION_MAX_REQUEST_OUTPUT_TOKENS = 16_384
private const val MAX_PARALLEL_COMPACTION_REQUESTS = 4
private const val MAX_FULL_CONTEXT_MAP_GROUPS = 8
/**
 * Cap the automatic-compaction raw tail at half of the trigger threshold (after reserving room
 * for the summary itself). Landing right at the trigger means the very next tool result crosses
 * it again, forcing a brand-new summary - a new request prefix and therefore a full cache miss -
 * on almost every turn. Leaving this much headroom lets several turns reuse the same cached
 * prefix before compaction has to fire again.
 */
private const val COMPACTION_TAIL_BUDGET_PERCENT = 50

/**
 * Raw messages a model-initiated `compact_context` call keeps verbatim. Matches the default of
 * the manual compress dialog (`CompressContextDialog`) so the two entry points behave the same.
 */
private const val COMPACTION_TOOL_KEEP_RECENT_MESSAGES = 32
private const val MIN_AUTOMATIC_TAIL_BUDGET_TOKENS = 512
/**
 * Streaming chunks can arrive once per token. Persisting every chunk rewrites all message nodes
 * and can throttle the provider, while persisting only at the end loses the visible response when
 * the user changes screens or the process is killed. Keep the durable snapshot reasonably fresh
 * without turning Room into the stream's bottleneck.
 */
private const val STREAMING_PERSIST_INTERVAL_MS = 500L

private fun Throwable.isContextLimitError(): Boolean {
    val markers = listOf(
        "context length",
        "context window",
        "maximum context",
        "max context",
        "context length exceeded",
        "maximum tokens",
        "prompt is too long",
        "prompt too long",
        "too many tokens",
        "token limit",
        "input is too long",
        "exceeds the model",
        "exceed.*context",
    )
    return generateSequence(this) { it.cause }
        .take(8)
        .any { cause ->
            val text = (cause.message.orEmpty() + " " + cause.toString())
                .lowercase()
                .replace('_', ' ')
            markers.any { marker ->
                if (marker.contains(".*")) Regex(marker).containsMatchIn(text) else marker in text
            }
        }
}

internal fun backgroundTextGenerationParams(
    model: Model,
    conversationId: Uuid,
    reasoningLevel: ReasoningLevel = ReasoningLevel.OFF,
): TextGenerationParams = TextGenerationParams(
    model = model,
    reasoningLevel = reasoningLevel,
    customHeaders = model.customHeaders,
    customBody = model.customBodies,
    sessionId = conversationId.toString(),
)

/**
 * Resolve the compression model's usable context ceiling. Shares one window with the reminder and
 * the automatic compaction trigger (see [Settings.getEffectiveContextLength]) so the compression
 * input budget is sized against the same number the rest of the pipeline reasons about.
 */
internal fun compactionContextLength(settings: Settings, model: Model): Int? =
    settings.getEffectiveContextLength(model)

/**
 * Resolve the model to compress against. `settings.compressModelId` defaults to (and is
 * user-selectable as) the "Auto" placeholder, a literal [Model] owned by the built-in
 * "RikkaLaw" provider, which ships disabled — so resolving it as a real model and then
 * discovering its provider is disabled used to surface as an opaque failure. Falls through, in
 * order: the configured model (unless it's the Auto placeholder or its provider is disabled),
 * the current chat model (same guard), then the first model belonging to any enabled provider.
 * Returns null only when none of those is usable.
 */
internal fun resolveCompressionModel(settings: Settings): Model? {
    fun Model.takeIfUsable(): Model? {
        if (id == DEFAULT_AUTO_MODEL_ID) return null
        val provider = findProvider(settings.providers) ?: return null
        return if (provider.enabled) this else null
    }

    settings.findModelById(settings.compressModelId)?.takeIfUsable()?.let { return it }
    settings.getCurrentChatModel()?.takeIfUsable()?.let { return it }
    return settings.providers
        .filter { it.enabled }
        .flatMap { it.models }
        .firstNotNullOfOrNull { it.takeIfUsable() }
}

/**
 * The model a generation runs on: a routed fallback ([overrideModelId]) wins for that single
 * attempt, otherwise [Settings.resolveChatModel] - the same chain the chat page's top bar, model
 * chip and send guard read, so what they show is what gets called.
 */
internal fun resolveGenerationModel(
    settings: Settings,
    conversation: Conversation,
    overrideModelId: Uuid? = null,
): Model? =
    overrideModelId?.let { settings.findModelById(it) }
        ?: settings.resolveChatModel(conversation.chatModelId, conversation.assistantId)

/** Message for the compression failure thrown when [resolveCompressionModel] finds nothing
 *  usable, naming the setting so the resulting error card is actionable. */
internal fun compressionModelUnavailableMessage(): String =
    "No enabled provider is available for compression. Set a different model under " +
        "\"Compress Model\" in Settings."

/**
 * Locates the [UIMessagePart.Tool] with [toolCallId] anywhere in [conversation]'s message
 * nodes, across every message version in each node (not just the currently-selected
 * branch) - the same scope [ChatService.handleToolApproval] mutates. Returns null if no
 * such part exists.
 */
internal fun findToolCallPart(conversation: Conversation, toolCallId: String): UIMessagePart.Tool? =
    conversation.messageNodes.asSequence()
        .flatMap { it.messages.asSequence() }
        .flatMap { it.parts.asSequence() }
        .filterIsInstance<UIMessagePart.Tool>()
        .firstOrNull { it.toolCallId == toolCallId }

/**
 * Returns [conversation] with the [UIMessagePart.Tool] matching [toolCallId] replaced by
 * [transform]'s result, wherever it appears (see [findToolCallPart]). Returns [conversation]
 * unchanged if no matching part exists.
 */
internal fun replaceToolCallPart(
    conversation: Conversation,
    toolCallId: String,
    transform: (UIMessagePart.Tool) -> UIMessagePart.Tool,
): Conversation {
    var found = false
    val updatedNodes = conversation.messageNodes.map { node ->
        node.copy(
            messages = node.messages.map { msg ->
                msg.copy(
                    parts = msg.parts.map { part ->
                        if (part is UIMessagePart.Tool && part.toolCallId == toolCallId) {
                            found = true
                            transform(part)
                        } else part
                    }
                )
            }
        )
    }
    return if (found) conversation.copy(messageNodes = updatedNodes) else conversation
}

/**
 * Result for a non-advancing automatic-compaction boundary (see
 * [ChatService.createAutomaticCompaction]): keep the existing compaction as a no-op rather
 * than aborting the turn, unless there is none to fall back to. Pure so the no-op-vs-throw
 * split is unit-testable without constructing a [ChatService].
 */
internal fun automaticCompactionNoOpResult(existingCompaction: ConversationCompaction?): ConversationCompaction =
    existingCompaction
        ?: throw IllegalStateException("No new messages available for automatic compaction")

/**
 * Records [compaction] via [onCreated] only when it is non-null, then returns it unchanged.
 * [ChatService.createAutomaticCompaction] returns null for a no-op boundary rather than the
 * pre-existing compaction (see its kdoc), specifically so its callers can tell a no-op apart
 * from a freshly created compaction when populating
 * [me.rerere.rikkalaw.data.ai.CompactedMessageView.newlyCreatedAutoCompaction] -- recording a
 * no-op there would attach a "context compacted" tool card announcing a compaction that never
 * happened. Pure so the capture rule is unit-testable without constructing a [ChatService].
 */
internal fun recordAutoCompactionIfCreated(
    compaction: ConversationCompaction?,
    onCreated: (ConversationCompaction) -> Unit,
): ConversationCompaction? {
    compaction?.let(onCreated)
    return compaction
}

/**
 * A turn "stalled" when it ended without producing text the user can read: a hard failure
 * (any error, including retry exhaustion), or a success whose final assistant message carries
 * only reasoning/tool parts (or a blank text part) with no non-blank [UIMessagePart.Text].
 * Deliberate non-goal: detecting mid-sentence truncation of a turn that DID produce text -
 * there is no reliable signal for that, so it is treated as not stalled.
 */
internal fun isStalledTurn(succeeded: Boolean, lastMessage: UIMessage?): Boolean {
    if (!succeeded) return true
    if (lastMessage == null || lastMessage.role != MessageRole.ASSISTANT) return false
    return lastMessage.parts.filterIsInstance<UIMessagePart.Text>().none { it.text.isNotBlank() }
}

internal fun createForkConversation(
    source: Conversation,
    messageNodes: List<MessageNode>,
): Conversation = Conversation(
    id = Uuid.random(),
    assistantId = source.assistantId,
    messageNodes = messageNodes,
    customSystemPrompt = source.customSystemPrompt,
    modeInjectionIds = source.modeInjectionIds,
    lorebookIds = source.lorebookIds,
    workspaceCwd = source.workspaceCwd,
    folderId = source.folderId,
)

data class ChatError(
    val id: Uuid = Uuid.random(),
    val title: String? = null,
    val error: Throwable,
    val conversationId: Uuid? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val solution: ChatErrorSolution? = null,
)

enum class ChatErrorSolution {
    CheckFastModelSettings,
}

private val inputTransformers by lazy {
    listOf(
        TimeReminderTransformer,
        PromptInjectionTransformer,
        PlaceholderTransformer,
        DocumentAsPromptTransformer,
        OcrTransformer,
    )
}

private val outputTransformers by lazy {
    listOf(
        ThinkTagTransformer,
        Base64ImageToLocalFileTransformer,
        RegexOutputTransformer,
    )
}

/** Aux-generation kind tracked by [AuxJobRegistry]. */
internal enum class AuxJobKind { TITLE, SUGGESTION }

/**
 * Tracks the in-flight title/suggestion job per (conversation, kind) so a burst of aux
 * generations can't pile up against the same llama.cpp server slot and evict the main
 * conversation's cached prompt prefix. [launch] cancels-and-replaces any previous job
 * registered for the same key; [cancelAll] cancels every job for one conversation without
 * touching another conversation's. Jobs deregister themselves on completion (success,
 * failure, or cancellation) so the map never accumulates entries for finished work.
 * Extracted as a small dependency-free class so this is unit-testable without an Android
 * runtime or a constructed [ChatService].
 */
internal class AuxJobRegistry {
    private val jobs = ConcurrentHashMap<Pair<Uuid, AuxJobKind>, Job>()

    fun launch(
        scope: CoroutineScope,
        conversationId: Uuid,
        kind: AuxJobKind,
        block: suspend () -> Unit,
    ): Job {
        val key = conversationId to kind
        jobs[key]?.cancel()
        // LAZY-start + register-before-start (mirrors ConversationSession.setJob) so the
        // completion handler below can never fire before the job is in the map.
        val job = scope.launch(start = CoroutineStart.LAZY) { block() }
        job.invokeOnCompletion { jobs.remove(key, job) }
        jobs[key] = job
        job.start()
        return job
    }

    fun cancelAll(conversationId: Uuid) {
        jobs.keys
            .filter { it.first == conversationId }
            .forEach { key -> jobs[key]?.cancel() }
    }

    /** True while a job is registered for this key. Test-observability hook for the
     *  deregister-on-completion guarantee [launch] documents. */
    internal fun isTracked(conversationId: Uuid, kind: AuxJobKind): Boolean =
        jobs.containsKey(conversationId to kind)
}

class ChatService(
    private val context: Application,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val memoryRepository: MemoryRepository,
    private val factRepository: MemoryFactRepository,
    private val factExtractor: FactExtractor,
    private val memoryLookup: MemoryLookupService,
    private val generationLoop: GenerationLoop,
    private val translationHandler: TranslationHandler,
    private val templateTransformer: TemplateTransformer,
    private val providerManager: ProviderManager,
    private val localTools: LocalTools,
    private val chatToolFactory: ChatToolFactory,
    val mcpManager: McpManager,
    private val filesManager: FilesManager,
    private val skillManager: SkillManager,
    /** P2 — unified policy decision point: auto-approval + token-budget snapshot. */
    private val policyEngine: me.rerere.rikkalaw.data.policy.PolicyEngine,
    private val workspaceRepository: WorkspaceRepository,
    private val folderRepository: FolderRepository,
    /** RikkaLaw - owns the knowledge-base vector index: its background sync and its search. */
    private val memoryIndex: MemoryIndexCoordinator,
    /** RikkaLaw - owns the tool catalogue's vectors, so `tool_search` can rank by meaning. */
    private val toolVectors: me.rerere.rikkalaw.data.vector.ToolVectorIndex,
    private val libraryIndex: me.rerere.rikkalaw.data.vector.LibraryIndexCoordinator,
    private val conversationIndex: me.rerere.rikkalaw.data.vector.ConversationIndexCoordinator,
    /** RikkaLaw workbench - tracks conversation-bound missions; artifact logging hooks below. */
    private val missionEngine: me.rerere.rikkalaw.data.mission.MissionEngine,
    /** One creation path for missions the model starts with `mission_create`. */
    private val missionCreationProvider: () -> me.rerere.rikkalaw.service.mission.MissionCreationService,
    /** Batch I — Task-level tool hooks (PreToolUse interception/PostToolUse observation). */
    private val missionToolHooks: me.rerere.rikkalaw.service.mission.MissionToolHooks,
    /** P5 — per-step run breakpoints, written from the loop's checkpoint hook. */
    private val runCheckpointRepository: me.rerere.rikkalaw.data.agentrun.RunCheckpointRepository,
    /** P6 — multi-run orchestration behind the `mission_dispatch` tool. */
    private val runOrchestrator: me.rerere.rikkalaw.service.run.RunOrchestrator,
    /**
     * Sub-agent runs dispatched from a conversation. Stopping a conversation has to take its
     * children down too — their generations run on their own scopes, so cancelling this
     * conversation's jobs leaves every dispatched run alive and spending.
     */
    private val subAgentRegistry: me.rerere.rikkalaw.subagent.SubAgentRegistry,
) {
    // workspace system prompt injection (depends on workspaceRepository, so constructed within the class)
    private val workspaceReminderTransformer = WorkspaceReminderTransformer(workspaceRepository)
     // RikkaLaw - <app_environment> system prompt injection (depends on workspaceRepository / libraryIndex, so constructed within the class)
    private val appEnvironmentTransformer = me.rerere.rikkalaw.data.ai.transformers
        .AppEnvironmentTransformer(workspaceRepository, libraryIndex)
    // T-16 — proactive recall: one knowledge-base search per new user message, injected as a
    // short file menu rather than as passages.
    private val autoRecallTransformer = me.rerere.rikkalaw.data.ai.transformers
        .AutoRecallTransformer(memoryIndex, workspaceRepository)

    // Unified session management
    private val sessions = ConcurrentHashMap<Uuid, ConversationSession>()
    private val _sessionsVersion = MutableStateFlow(0L)

    // Title/suggestion aux-generation jobs, keyed per conversation - see AuxJobRegistry.
    private val auxJobs = AuxJobRegistry()

    // Model routing state: when the current model's generation fails after all
    // internal retries, this holds cooldown timers and picks the next candidate
    // from the user's favourites list. Pure in-memory — nothing persists.
    private val modelRouter = ModelRouter(
        nowMs = { android.os.SystemClock.elapsedRealtime() },
    )

    /**
     * Per-conversation mutex serialising state-mutating operations: handleToolApproval,
     * stopGeneration, the chunk-handling save path, and explicit DB writes. Without this
     * the audit reports identified multiple write races where a fresh approval mutation
     * gets clobbered by a concurrent write from a stale snapshot. Generation chunks
     * themselves are NOT held under this mutex — only the persist boundaries.
     */
    private val sessionMutexes = ConcurrentHashMap<Uuid, Mutex>()
    private fun mutexFor(conversationId: Uuid): Mutex =
        sessionMutexes.getOrPut(conversationId) { Mutex() }

    private val compactionMutexes = ConcurrentHashMap<Uuid, Mutex>()
    private fun compactionMutexFor(conversationId: Uuid): Mutex =
        compactionMutexes.getOrPut(conversationId) { Mutex() }

    /** Serialises full conversation rewrites, including periodic streaming snapshots. */
    private val persistenceMutexes = ConcurrentHashMap<Uuid, Mutex>()
    private fun persistenceMutexFor(conversationId: Uuid): Mutex =
        persistenceMutexes.getOrPut(conversationId) { Mutex() }

    /**
     * T-03 / (1) - per-conversation activation state for the progressive tool catalog.
     *
     * Deliberately session-scoped and never persisted: which schemas the model opened is
     * discovery state, not user data, and losing it merely costs the model one extra
     * `tool_search` round-trip. [ToolActivationState] prunes names that leave the catalog on the
     * next turn, so a deleted server cannot leave a stale activation behind.
     */
    private val toolActivations = ConcurrentHashMap<Uuid, ToolActivationState>()

    private fun toolActivationFor(conversationId: Uuid): ToolActivationState =
        toolActivations.getOrPut(conversationId) { ToolActivationState() }

    /**
     * Builds the model-facing definition for one MCP tool. Extracted from the tool assembly block
     * so the direct surface and the catalog surface emit byte-identical definitions - if they
     * ever drift, a tool the model activates would behave differently from the same tool when
     * exposed directly.
     */
    private fun buildMcpTool(
        serverId: Uuid,
        serverName: String,
        tool: me.rerere.rikkalaw.data.ai.mcp.McpTool,
    ): Tool {
        // Namespace MCP tools by a server-id slug so two enabled servers that each expose a tool
        // of the same name don't collide (which would 400 or mis-route to whichever server
        // registered last). Built by the same buildMcpToolName helper mcp_list_tools uses to
        // advertise this name to the model (#88), so the two can never drift. The execute lambda
        // below still calls callTool with the REAL tool.name, since the namespacing exists only
        // on the model-facing surface.
        val mcpToolName = me.rerere.rikkalaw.data.ai.mcp.buildMcpToolName(serverId, serverName, tool.name)
        return Tool(
            name = mcpToolName,
            description = tool.description ?: "",
            parameters = { tool.inputSchema },
            // MCP servers' tool surfaces are opaque to us - we can't tell read from write or safe
            // from destructive - so every MCP call asks by default. `mcp__*` asks in Semi/Manual
            // regardless of the user's blacklist; Auto mode waives it (Decided 2026-10-16), and only
            // the named floor (mcp_add / mcp_update / …) still confirms every call. The HARDLINE
            // floor still applies via HardlineCommandGuard's `mcp__*` branch, which scans every
            // string arg for shell-content patterns (rm -rf /, mkfs, shutdown, encoded payloads).
            needsApproval = { true },
            execute = {
                mcpManager.callTool(serverId, tool.name, it.jsonObject)
            },
        )
    }

    /**
     * Catalog summary for one MCP tool. Kept short on purpose: the catalog exists to avoid
     * shipping full schemas, so a summary that grew to schema size would defeat it. The
     * `[untrusted]` marker matters - an MCP server's description is data we did not author, and
     * it is now the only thing the model sees before deciding to open the tool.
     */
    private fun mcpCatalogSummary(tool: me.rerere.rikkalaw.data.ai.mcp.McpTool): String {
        val firstLine = tool.description
            .orEmpty()
            .lineSequence()
            .firstOrNull { line -> line.isNotBlank() }
            .orEmpty()
            .trim()
        if (firstLine.isEmpty()) {
            return "[untrusted] External MCP tool with no description."
        }
        return "[untrusted] " + firstLine.take(TOOL_CATALOG_MAX_SUMMARY_CHARS)
    }


    /**
     * A monotonically increasing marker lets a flush tell whether a newer stream chunk arrived
     * while the Room transaction was in progress. Removing only the marker we observed avoids
     * dropping that newer dirty state.
     */
    private val streamingPersistenceSequence = AtomicLong(0L)
    private val pendingStreamingPersistence = ConcurrentHashMap<Uuid, Long>()
    private val lastStreamingPersistAt = ConcurrentHashMap<Uuid, Long>()

    // This starts before the chat coroutine is dispatched, so a user can background the app
    // immediately after pressing Send without racing the foreground-service promotion.
    private val foregroundWorkTracker = ForegroundWorkTracker(
        onFirstAcquire = { ChatGenerationForegroundService.start(context) },
        onLastRelease = { ChatGenerationForegroundService.stop(context) },
    )

    /**
     * P2-08 — a foreground-service claim for work that is not a chat generation.
     *
     * [me.rerere.rikkalaw.subagent.SubAgentEngine] holds one claim for the whole life of a
     * sub-agent run, because a background dispatch can outlive the parent turn and spans gaps —
     * tool execution, a concurrency-slot wait, the parent-notification wait — where none of our
     * generations is in flight, so the service would otherwise stop and the process become
     * reclaimable mid-orchestration.
     *
     * The claim lands on the same [foregroundWorkTracker] the generations use, so the service
     * starts on the first claim and stops on the last: an orchestration ending cannot stop a
     * service a live generation still needs, and a tracker back at zero cannot leave the service
     * running with no active run (the P2-08 red line). The returned callback is idempotent; call
     * it from the `finally` that ends the owning work so a cancelled or failed run releases too.
     */
    fun retainForegroundForActiveRun(): () -> Unit = foregroundWorkTracker.acquire()

    /**
     * Per-conversation notification id / PendingIntent request-code allocator.
     *
     * conversationId.hashCode() (the previous scheme) can collide across different
     * conversationIds, which would let one conversation's live-update notification refresh
     * clobber another's, or let a stale PendingIntent's FLAG_UPDATE_CURRENT silently repoint
     * at the wrong conversation. This registry hands out a distinct, stable sequence number
     * per conversationId instead: stable so repeated calls keep landing on the same
     * notification/PendingIntent (update-in-place, no stacking), collision-free since two
     * different conversationIds can never share a slot.
     */
    private val conversationNotificationSequence = ConcurrentHashMap<Uuid, Int>()
    private val nextConversationNotificationSequence = AtomicInteger(0)

    private fun notificationSequenceFor(conversationId: Uuid): Int =
        conversationNotificationSequence.computeIfAbsent(conversationId) {
            nextConversationNotificationSequence.incrementAndGet()
        }

    /**
     * Hydrate the in-memory session for [conversationId] from disk if it's currently
     * blank. Used by entry points (callback handlers, approval handlers) that may be hit
     * after a process restart with an empty session map — without this they read an
     * empty Conversation, mutate it, and `saveConversation` then OVERWRITES the persisted
     * state with empty content (silent data loss). Idempotent and cheap when the session
     * is already populated.
     */
    suspend fun ensureHydrated(conversationId: Uuid) {
        val session = getOrCreateSession(conversationId)
        if (session.state.value.messageNodes.isEmpty()) {
            val fromDb = conversationRepo.getConversationById(conversationId) ?: return
            if (fromDb.messageNodes.isNotEmpty()) {
                session.state.value = fromDb
            }
        }
    }

    // Conversations we have already told that the selected model can't use tools. Kept so the
    // warning below fires once per conversation instead of on every turn — see its call site.
    private val toolUnavailableWarned = ConcurrentHashMap.newKeySet<Uuid>()

    // error status
    private val _errors = MutableStateFlow<List<ChatError>>(emptyList())
    /**
     * The number of "generated aborts" per session (API 4xx/5xx, network disconnection, streaming parsing crash...).
     *
     * This type of failure will not be thrown upward: `handleMessageComplete` convert it into a ChatError and end it normally.
     * So the life cycle of run thinks that it has finished running - the round of error interruption is recorded as COMPLETED, and the breakpoint is deleted.
     * AFTER_FAILURE hook never fires. The count only increases, and the caller uses "whether the count of this round has changed" to judge.
     * There will be no misjudgment due to residual status.
     */
    private val generationFailures = java.util.concurrent.ConcurrentHashMap<Uuid, Long>()

    /** The cumulative number of generation failures in this session (used to determine whether a certain round was interrupted by an error). */
    fun generationFailureCount(conversationId: Uuid): Long =
        generationFailures[conversationId] ?: 0L
    val errors: StateFlow<List<ChatError>> = _errors.asStateFlow()

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
    ) {
        if (error is CancellationException) return
        _errors.update {
            // Cap the retained errors: nothing else bounds this list, and headless /
            // cron surfaces never dismiss errors, so a flapping provider would grow it
            // (and every SSE subscriber's copy of it) for the life of the process.
            (it + ChatError(title = title, error = error, conversationId = conversationId, solution = solution))
                .takeLast(MAX_RETAINED_ERRORS)
        }
    }

    fun dismissError(id: Uuid) {
        _errors.update { list -> list.filter { it.id != id } }
    }

    fun clearAllErrors() {
        _errors.value = emptyList()
    }

    // Generate completion flow
    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    // Foreground status management
    private val _isForeground = MutableStateFlow(false)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    private val lifecycleObserver = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_START -> _isForeground.value = true
            Lifecycle.Event.ON_STOP -> {
                _isForeground.value = false
                // A user leaving the app does not cancel AppScope generation. Flush the latest
                // in-memory stream state while the process is still alive so returning to the
                // conversation (or an imminent process kill) never falls behind the UI.
                appScope.launch(Dispatchers.IO) {
                    runCatching { flushStreamingPersistence() }
                        .onFailure { Log.w(TAG, "flushStreamingPersistence on stop failed", it) }
                }
            }
            else -> {}
        }
    }

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(lifecycleObserver)
    }

    fun cleanup() = runCatching {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(lifecycleObserver)
        sessions.values.forEach { it.cleanup() }
        sessions.clear()
        sessionMutexes.clear()
        compactionMutexes.clear()
        persistenceMutexes.clear()
        pendingStreamingPersistence.clear()
        lastStreamingPersistAt.clear()
    }.onFailure {
        // Don't let a teardown hiccup escape, but don't swallow it silently either —
        // a failure here can leave the lifecycle observer registered (slow leak).
        Log.w(TAG, "cleanup failed", it)
    }

    // ---- Session Management ----

    private fun getOrCreateSession(conversationId: Uuid): ConversationSession {
        return sessions.computeIfAbsent(conversationId) { id ->
            val settings = settingsStore.settingsFlow.value
            ConversationSession(
                id = id,
                initial = Conversation.ofId(
                    id = id,
                    assistantId = settings.getCurrentAssistant().id
                ),
                scope = appScope,
                onIdle = { removeSession(it) },
                onGenerationFinished = { id, cause ->
                    val session = sessions[id]
                    if (cause != null) session?.messageQueue?.pause()
                    if (session?.state?.value?.currentMessages?.any { message ->
                            message.parts.any { it is UIMessagePart.Tool && it.isPending }
                        } == true) {
                        session.messageQueue.failReplyWaiters(context.getString(R.string.chat_page_voice_tool_approval))
                    }
                    appScope.launch { dispatchNextQueuedMessage(id) }
                    appScope.launch { missionEngine.onGenerationFinished(id.toString()) }
                },
            ).also {
                _sessionsVersion.value++
                Log.i(TAG, "createSession: $id (total: ${sessions.size + 1})")
            }
        }
    }

    private fun removeSession(conversationId: Uuid) {
        val session = sessions[conversationId] ?: return
        if (session.isInUse) {
            Log.d(TAG, "removeSession: skipped $conversationId (still in use)")
            return
        }
        if (sessions.remove(conversationId, session)) {
            session.cleanup()
            // Evict the per-conversation mutex so it doesn't accumulate forever.
            // dropSession() already removes it; removeSession() (idle eviction path)
            // was previously missing this cleanup, causing a slow leak on heavy-use
            // sessions where many conversations cycle in and out of memory.
            sessionMutexes.remove(conversationId)
            compactionMutexes.remove(conversationId)
            // Ephemeral per-conversation bookkeeping that used to outlive the session:
            // none of it is persisted, and toolActivations is documented session-scoped
            // ("losing it merely costs one extra tool_search round-trip"). Headless and
            // cron runs mint a fresh conversation per run, so without this these four
            // maps grew by one entry per run for the life of the process.
            toolActivations.remove(conversationId)
            generationFailures.remove(conversationId)
            toolUnavailableWarned.remove(conversationId)
            conversationNotificationSequence.remove(conversationId)
            if (!pendingStreamingPersistence.containsKey(conversationId)) {
                persistenceMutexes.remove(conversationId)
                lastStreamingPersistAt.remove(conversationId)
            }
            _sessionsVersion.value++
            Log.i(TAG, "removeSession: $conversationId (remaining: ${sessions.size})")
        }
    }

    /**
     * Force-drop the in-memory session for [conversationId] regardless of refcount /
     * generation status. Used by /new in TelegramBotService to make sure a straggler
     * coroutine writing back to the session can't resurrect the conversation after the
     * user reset it. Safe to call when no session exists — no-op.
     */
    fun dropSession(conversationId: Uuid) {
        val session = sessions.remove(conversationId) ?: return
        session.cleanup()
        sessionMutexes.remove(conversationId)
        compactionMutexes.remove(conversationId)
        toolActivations.remove(conversationId)
        generationFailures.remove(conversationId)
        toolUnavailableWarned.remove(conversationId)
        conversationNotificationSequence.remove(conversationId)
        pendingStreamingPersistence.remove(conversationId)
        lastStreamingPersistAt.remove(conversationId)
        persistenceMutexes.remove(conversationId)
        _sessionsVersion.value++
        Log.i(TAG, "dropSession: $conversationId (remaining: ${sessions.size})")
    }

    // ---- Reference management ----

    fun addConversationReference(conversationId: Uuid) {
        getOrCreateSession(conversationId).acquire()
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessions[conversationId]?.release()
    }

    private fun launchWithConversationReference(
        conversationId: Uuid,
        block: suspend () -> Unit
    ): Job = appScope.launch {
        addConversationReference(conversationId)
        try {
            block()
        } finally {
            removeConversationReference(conversationId)
        }
    }

    /**
     * Like [launchWithConversationReference], but goes through [auxJobs] so launching this
     * [kind] for [conversationId] again cancels-and-replaces the previous one, and a new main
     * generation can cancel every aux job for that conversation via [AuxJobRegistry.cancelAll].
     */
    private fun launchAuxJob(
        conversationId: Uuid,
        kind: AuxJobKind,
        block: suspend () -> Unit,
    ): Job = auxJobs.launch(appScope, conversationId, kind) {
        addConversationReference(conversationId)
        try {
            block()
        } finally {
            removeConversationReference(conversationId)
        }
    }

    // ---- Conversation status access ----

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> {
        return getOrCreateSession(conversationId).state
    }

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> {
        val session = sessions[conversationId] ?: return flowOf(null)
        return session.generationJob
    }

    /**
     * True while the conversation's current turn is parked on a tool call the human has not
     * answered.
     *
     * Read by the run watcher: an interactive (SEMI/MANUAL) round goes idle *because* of this,
     * and treating that idle as "the round is over" settled the ledger and journaled
     * RUN_FINISHED under a generation that was about to continue.
     */
    fun hasPendingToolApprovals(conversationId: Uuid): Boolean {
        val conversation = sessions[conversationId]?.state?.value ?: return false
        return conversation.messageNodes.any { node ->
            node.currentMessage.parts.any { part -> part is UIMessagePart.Tool && part.isPending }
        }
    }

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> {
        return getOrCreateSession(conversationId).processingStatus
    }

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> {
        return _sessionsVersion.flatMapLatest {
            val currentSessions = sessions.values.toList()
            if (currentSessions.isEmpty()) {
                flowOf(emptyMap())
            } else {
                combine(currentSessions.map { s ->
                    s.generationJob.map { job -> s.id to job }
                }) { pairs ->
                    pairs.filter { it.second != null }.toMap()
                }
            }
        }
    }

    private fun launchGenerationJob(
        conversationId: Uuid,
        keepAliveInBackground: Boolean = true,
        block: suspend () -> Unit,
    ): Job {
        if (!keepAliveInBackground) return appScope.launch(start = CoroutineStart.LAZY) { block() }

        val releaseForegroundWork = foregroundWorkTracker.acquire()
        return appScope.launch(start = CoroutineStart.LAZY) {
            try {
                awaitForegroundWorkReady()
                block()
            } finally {
                releaseForegroundWork()
            }
        }
    }


    // ----Initialization dialogue----

    suspend fun initializeConversation(conversationId: Uuid) {
        getOrCreateSession(conversationId) // Make sure the session exists
        val conversation = conversationRepo.getConversationById(conversationId)
        if (conversation != null) {
            updateConversation(conversationId, conversation)
            settingsStore.updateAssistant(conversation.assistantId)
            // RikkaLaw - opening a conversation is when the index is about to be wanted, and it is
            // the only moment the app reliably sees. Debounced inside, so flicking between
            // conversations does not re-scan a directory the last few minutes already covered;
            // failures are logged there and never reach this call.
            runCatching {
                AssistantResolver.byId(settingsStore.settingsFlow.value, conversation.assistantId)
            }.getOrNull()?.let { assistant ->
                memoryIndex.requestSync(assistant)
                // P4 — the file library, on the same trigger and the same debounce. A round
                // reads only what its budget allows, so the first pass over a large library is
                // one background round rather than a stall, and the next continues it.
                libraryIndex.requestSync(assistant)
            }
        } else {
            // A send can race this asynchronous initialization for a brand-new conversation.
            // Once the session already contains a user message, never replace it with the
            // assistant preset that was computed from the stale empty snapshot.
            if (getConversationFlow(conversationId).value.messageNodes.isNotEmpty()) return
            // Create a new conversation and add a preset message
            val currentSettings = settingsStore.settingsFlowRaw.first()
            val assistant = currentSettings.getCurrentAssistant()
            val newConversation = Conversation.ofId(
                id = conversationId,
                assistantId = assistant.id,
                newConversation = true
            ).updateCurrentMessages(assistant.presetMessages)
            updateConversation(conversationId, newConversation)
        }
    }

    // ---- Send message ----

    fun getMessageQueueFlow(conversationId: Uuid): StateFlow<MessageQueueState> =
        getOrCreateSession(conversationId).messageQueue.state

    fun removeQueuedMessage(conversationId: Uuid, messageId: Uuid) {
        sessions[conversationId]?.messageQueue?.remove(messageId)?.let(::cleanupQueuedAttachments)
        dispatchNextQueuedMessage(conversationId)
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessions[conversationId]?.messageQueue?.beginEdit(messageId)

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null
    ) {
        sessions[conversationId]?.messageQueue?.finishEdit(messageId, parts)
            ?.let(::cleanupQueuedAttachments)
        dispatchNextQueuedMessage(conversationId)
    }

    private fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // Unopened sessions and unchecked branches may also reference the same attachment.
                val persistedReferences =
                    candidates.filter { conversationRepo.hasFileReference(it) }.toSet()
                // The queue may have been pushed while the database query was pending, re-reading the memory reference before deleting it.
                val currentSessions = sessions.values.toList()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.messageQueue.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences
                if (unusedFiles.isNotEmpty()) {
                    filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Keep files when references cannot be confirmed to avoid accidental deletion.
                Log.w(TAG, "Failed to clean queued attachments", e)
            }
        }
    }

    fun resumeMessageQueue(conversationId: Uuid) {
        sessions[conversationId]?.messageQueue?.resume()
        dispatchNextQueuedMessage(conversationId)
    }

    fun sendMessage(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
        interject: MessageInterject? = null,
        origin: MessageOrigin? = null,
    ) {
        if (content.isEmptyInputMessage()) return
        val session = getOrCreateSession(conversationId)
        synchronized(session) {
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            session.messageQueue.enqueue(content, answer, interject = interject, origin = origin)
            dispatchNextQueuedMessage(conversationId)
        }
    }

    /**
     * Interrupt during generation: Incorporate user messages into the next model request of the current round, instead of queuing it after the end of this round.
     *
     * The difference with [sendMessage]: [sendMessage] will enter the MessageQueue during generation and must wait for the entire
     * Distributed after the turn ends; the insert is consumed by GenerationLoop before the next model request, and the model can see it immediately
     * New commands and reorientation.
     *
     * @return true has been staged and will be merged at the next safe point; false there is currently no build in progress (idle or
     * pending tool approval), the caller should keep the draft and prompt the user.
     */
    fun interjectMessage(conversationId: Uuid, content: List<UIMessagePart>): Boolean {
         // Pure.3 interject UI uses the rikkalaw steer pipeline: plain text only, injected before the
         // next model request and recorded in the transcript with answer = false.
        val plainText = InterjectPolicy.plainTextOf(content) ?: return false
        return steer(conversationId, plainText)
    }

    /**
     * Batch H — Steer on the fly.
     *
     * Treat "queuing" and "interrupting" differently:
     * - When **generating**, the user often wants to correct the direction ("Don't use plan A, use plan B instead"), wait until the end of this round
     * It's too late: the model may have been done in the wrong direction. At this time, insert the words through [ConversationInjections]
     * The next model request in this round (synthesizing user messages, no dropping into the library, no rendering), the model can be seen in the next step;
     * At the same time, use `answer = false` to add this message to the session record to ensure that the user can also find it in the transcript.
     * And no more redundant spawns will be triggered.
     * - If false is not returned when generating (or with pictures/files), the caller will send/queue it normally.
     *
     * Starting from batch I, quest sessions are no longer limited: interruptions in normal conversations are also meaningful. The rules are drawn in
     * [me.rerere.rikkalaw.runtime.InterjectPolicy] (pure function, with single test): has session + is generating + plain text.
     *
     * @return true = has been delivered as an interrupt; false = there is no session being generated, the caller should send it normally.
     */
    fun steer(conversationId: Uuid, text: String): Boolean {
        val session = sessions[conversationId]
        val plainText = text.trim()
        if (!InterjectPolicy.canInterject(
                hasSession = session != null,
                isGenerating = session?.isGenerating == true,
                plainText = plainText,
            )
        ) return false
        val live = session ?: return false

        val inMission = MissionSessions.missionIdFor(conversationId.toString()) != null
        // There are still tools that have not been run in this round → There must be another model request after the tool results are returned, you can see it in the next step;
        // Otherwise (plain text answer to normal dialogue) the model may no longer be requested this round and can only be promised to "take effect after the end of this round".
        val hasUnfinishedToolWork = live.state.value.currentMessages.any { message ->
            message.parts.any { part -> part is UIMessagePart.Tool && (!part.isExecuted || part.isPending) }
        }
        val stage = InterjectPolicy.stage(inMission, hasUnfinishedToolWork)

        ConversationInjections.push(
            conversationId,
            InterjectPolicy.injectionText(plainText, inMission),
        )
        // Supplement transcript: answer = false will only drop the message and will not start a round of generation.
        sendMessage(
            conversationId = conversationId,
            content = listOf(UIMessagePart.Text(plainText)),
            answer = false,
            interject = stage,
        )
        Log.i(TAG, "steer: injected into conversation $conversationId (mission=$inMission, stage=$stage)")
        return true
    }

    /** Enqueue immediately; the result belongs to this item even after edits or later turns. */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = getOrCreateSession(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            check(text.isNotBlank()) { context.getString(R.string.chat_page_voice_empty) }
            check(!session.messageQueue.state.value.paused || session.messageQueue.state.value.messages.isEmpty()) {
                context.getString(R.string.chat_page_voice_resume_queue)
            }
            check(session.state.value.currentMessages.none { message ->
                message.parts.any { it is UIMessagePart.Tool && it.isPending }
            }) { context.getString(R.string.chat_page_voice_tools_before_resume) }
            if (session.messageQueue.state.value.messages.isEmpty()) session.messageQueue.resume()
            session.messageQueue.enqueue(listOf(UIMessagePart.Text(text)), reply = reply)
            dispatchNextQueuedMessage(conversationId)
        }
        return reply
    }

    private fun dispatchNextQueuedMessage(conversationId: Uuid): Job? {
        val session = sessions[conversationId] ?: return null
        synchronized(session) {
            // A pending tool approval is still part of the current turn.
            if (session.getJob() != null || session.state.value.currentMessages.any { message ->
                    message.parts.any { it is UIMessagePart.Tool && it.isPending }
                }) return null
            val next = session.messageQueue.takeNext() ?: return null
            session.submittingMessage = next
            return sendQueuedMessage(session, next)
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        val conversationId = session.id
        val content = queued.parts
        val answer = queued.answer
        val job = launchGenerationJob(
            conversationId = conversationId,
            keepAliveInBackground = answer,
        ) {
            try {
                finishInterruptedPendingTools(conversationId)

                // The chat screen can be recreated before its asynchronous initialization
                // finishes. Load the durable conversation before taking the snapshot used for
                // the new user message, otherwise that message can be appended to an empty
                // in-memory session and visually replace the recovered history.
                ensureHydrated(conversationId)
                val currentConversation = session.state.value
                // Resolve the assistant from the conversation's own assistantId, not the
                // global current-assistant pointer — otherwise switching assistants mid-
                // generation makes one conversation preprocess input with another's config.
                val settings = settingsStore.settingsFlow.first()
                val assistant = AssistantResolver.forConversation(
                    assistants = settings.assistants,
                    conversationAssistantId = currentConversation.assistantId,
                    currentAssistantId = settings.assistantId,
                ).assistant
                val processedContent = preprocessUserInputParts(content, assistant)

                // Add message to list
                val withUser = currentConversation.copy(
                    messageNodes = currentConversation.messageNodes + UIMessage(
                        role = MessageRole.USER,
                        parts = processedContent,
                        interject = queued.interject,
                        origin = queued.origin,
                    ).toMessageNode(),
                )
                saveConversation(conversationId, withUser)
                session.submittingMessage = null

                // Phase 16 — fast-path router. If the assistant has it enabled and the user's
                // message matches a deterministic intent, run the matching tool and inject the
                // result as a synthetic assistant message — skipping the LLM entirely.
                // Conservative: any match failure (tool throws, no result) falls back to the
                // normal LLM path. Headless conversations and non-text messages are skipped.
                val routedHandled = if (answer)
                    tryFastPathRoute(conversationId, processedContent, withUser, assistant)
                else false

                // Start completion — only if router didn't handle the turn
                if (answer && !routedHandled) {
                    handleMessageComplete(conversationId)
                }

                queued.reply?.completeWith(runCatching {
                    val messages = session.state.value.currentMessages
                    check(!session.messageQueue.state.value.paused) { context.getString(R.string.chat_page_voice_generation_failed) }
                    check(messages.none { message -> message.parts.any { it is UIMessagePart.Tool && it.isPending } }) {
                        context.getString(R.string.chat_page_voice_tool_approval)
                    }
                    val previousIds = currentConversation.currentMessages.map { it.id }.toSet()
                    messages.filter { it.id !in previousIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
                // Voice owns playback, including when its observer has already left the page.
                // The ordinary autoplay collector must not read a late voice reply again.
                if (queued.reply == null) _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                queued.reply?.completeExceptionally(e)
                e.printStackTrace()
                if (e is CancellationException) throw e
                session.messageQueue.pause()
                addError(e, conversationId, title = context.getString(R.string.error_title_send_message))
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) queued.reply?.completeExceptionally(cause)
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) session.submittingMessage = null
            }
        }
        // A fresh main generation makes any in-flight title/suggestion request for this
        // conversation redundant, and letting it keep running alongside the new request just
        // adds a second concurrent connection to the same server (see AuxJobRegistry kdoc).
        auxJobs.cancelAll(conversationId)
        session.setJob(job)
        return job
    }

    /**
     * Phase 16 — fast-path router entry. Returns `true` if the router successfully handled
     * the turn (synthesised an assistant message and stored it) so the caller knows to skip
     * the normal LLM dispatch. Returns `false` to fall through.
     */
    private suspend fun tryFastPathRoute(
        conversationId: Uuid,
        userParts: List<UIMessagePart>,
        afterUserSave: me.rerere.rikkalaw.data.model.Conversation,
        assistant: Assistant,
    ): Boolean {
        // Headless paths (cron / sub-agent / external-automation / workflow) must always go
        // through the LLM — the fast-path is a per-user-turn optimisation, not a system-flow.
        if (me.rerere.rikkalaw.data.ai.tools.HeadlessConversations.isHeadless(conversationId)) return false

        // assistant is resolved from the conversation's own assistantId by the caller — do NOT
        // re-read the global getCurrentAssistant() here or a mid-turn assistant switch makes the
        // router read fastPathRouterEnabled / localTools off the wrong assistant.
        if (!assistant.fastPathRouterEnabled) return false

        val userText = userParts.filterIsInstance<UIMessagePart.Text>().joinToString(" ") { it.text }.trim()
        if (userText.isBlank()) return false

        val match = me.rerere.rikkalaw.skills.FastPathRouter.route(userText) ?: return false

        // Tool list construction is non-trivial on assistants with many enabled categories
        // (allocates a fresh List<Tool> each call). Defer until AFTER a router match so the
        // common no-match path stays at a single regex scan + an early return.
        // Fast-path is gated on !isHeadless above; pass the caller context so any tools the
        // router fires inherit the right assistant id (workflows / sub-agents / etc).
        me.rerere.rikkalaw.subagent.SubAgentDispatchProfileRules
            .setLiveDispatchProfile(settingsStore.settingsFlow.first().subAgentDispatchProfile)
        val tools = ToolSurfaceResolver.resolve(
            localTools = localTools,
            assistant = assistant,
            context = ToolSurfaceResolver.fastPathContext(assistant, conversationId),
        )
        val tool = tools.firstOrNull { it.name == match.toolName } ?: run {
            android.util.Log.d("FastPathRouter", "matched intent=${match.intent} but tool=${match.toolName} not registered for assistant; falling through")
            return false
        }

        // Defence-in-depth — even though v1's intent set is read-only, run HARDLINE here so
        // that adding a side-effecting intent later (e.g. "set brightness 50%") can't bypass
        // the floor by routing around the LLM-tool-call path that normally enforces it.
        val hardlineReason = me.rerere.rikkalaw.runtime.tools.HardlineCommandGuard
            .checkTool(match.toolName, match.args.toString())
        if (hardlineReason != null) {
            android.util.Log.w("FastPathRouter", "hardline-blocked intent=${match.intent} tool=${match.toolName}: $hardlineReason; falling through to LLM")
            return false
        }

        val rendered: String = try {
            val out = tool.execute(match.args)
            val rawText = out.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
            val parsed = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(rawText).jsonObject
            }.getOrNull()
            val formatted = if (match.format != null && parsed != null) {
                runCatching { match.format.invoke(parsed) }
                    .onFailure { Log.w("FastPathRouter", "formatter for intent=${match.intent} threw; falling back to raw text", it) }
                    .getOrNull()
            } else null
            // Fall back to raw text if formatter throws or produces nothing.
            formatted?.takeIf { it.isNotBlank() } ?: rawText
        } catch (t: Throwable) {
            android.util.Log.w("FastPathRouter", "tool ${match.toolName} threw, falling back to LLM", t)
            me.rerere.rikkalaw.skills.FastPathRouterLog.record(
                me.rerere.rikkalaw.skills.FastPathRouterLog.Entry(
                    whenMs = System.currentTimeMillis(),
                    intent = match.intent,
                    toolName = match.toolName,
                    userText = userText.take(120),
                    resultPreview = "tool threw: ${t.message?.take(80)}",
                    skippedLlm = false,
                )
            )
            return false
        }

        // Inject synthetic assistant message into the conversation.
        val withAssistant = afterUserSave.copy(
            messageNodes = afterUserSave.messageNodes + UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(UIMessagePart.Text(rendered)),
            ).toMessageNode(),
        )
        saveConversation(conversationId, withAssistant)
        me.rerere.rikkalaw.skills.FastPathRouterLog.record(
            me.rerere.rikkalaw.skills.FastPathRouterLog.Entry(
                whenMs = System.currentTimeMillis(),
                intent = match.intent,
                toolName = match.toolName,
                userText = userText.take(120),
                resultPreview = rendered.take(200),
                skippedLlm = true,
            )
        )
        return true
    }

    private fun preprocessUserInputParts(
        parts: List<UIMessagePart>,
        assistant: Assistant,
    ): List<UIMessagePart> {
        return parts.map { part ->
            when (part) {
                is UIMessagePart.Text -> {
                    part.copy(
                        text = part.text.replaceRegexes(
                            assistant = assistant,
                            scope = AssistantAffectScope.USER,
                            visual = false
                        )
                    )
                }

                else -> part
            }
        }
    }

    // ---- Regenerate message ----

    fun regenerateAtMessage(
        conversationId: Uuid,
        message: UIMessage,
        regenerateAssistantMsg: Boolean = true
    ) = synchronized(getOrCreateSession(conversationId)) {
        val session = getOrCreateSession(conversationId)
        val previousJob = session.getJob()

        val releaseForegroundWork = foregroundWorkTracker.acquire()
        val job = appScope.launch {
            try {
                awaitForegroundWorkReady()
                previousJob?.join()
                val conversation = session.state.value

                // Locate the message's node up front. indexOf returns -1 when the node is no
                // longer in the conversation (e.g. it was edited or removed between the tap and
                // here). Both branches index off this: the USER branch would subList(0, 0) and
                // silently wipe the conversation, and the regenerate branch builds `0..<-1`,
                // whose endInclusive is -2, which handleMessageComplete turns into
                // subList(0, -1) and crashes ("fromIndex(0) > toIndex(-1)"). Bail on not-found.
                val node = conversation.getMessageNodeByMessage(message)
                val indexAt = conversation.messageNodes.indexOf(node)
                if (indexAt < 0) {
                    Log.w(TAG, "regenerateAtMessage: node for message ${message.id} not in conversation; skipping")
                    return@launch
                }
                if (message.role == MessageRole.USER) {
                    // If it is a user message, it ends at the current message
                    val newConversation = conversation.copy(
                        messageNodes = conversation.messageNodes.subList(0, indexAt + 1)
                    )
                    clearCompactionIfPrefixChanged(
                        conversationId,
                        before = conversation.messageNodes,
                        after = newConversation.messageNodes,
                        reason = "regenerate from user message",
                    )
                    saveConversation(conversationId, newConversation)
                    handleMessageComplete(conversationId)
                } else {
                    if (regenerateAssistantMsg) {
                        clearCompactionIfPrefixChanged(
                            conversationId,
                            before = conversation.messageNodes,
                            after = conversation.messageNodes.take(indexAt),
                            reason = "regenerate assistant message",
                        )
                        handleMessageComplete(conversationId, messageRange = 0..<indexAt)
                    } else {
                        saveConversation(conversationId, conversation)
                    }
                }

                _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                session.messageQueue.pause()
                addError(e, conversationId, title = context.getString(R.string.error_title_regenerate_message))
            } finally {
                releaseForegroundWork()
            }
        }

        // Same reasoning as sendQueuedMessage: a regenerate is a fresh main generation, so
        // drop any in-flight title/suggestion request for this conversation instead of
        // racing it against the regenerate.
        auxJobs.cancelAll(conversationId)
        session.setJob(job)
    }

    // ---- Process tool call approval ----

    /** Scope of an "approve" decision. Once = this single tool call only. ChatScope =
     *  every future call of the same tool name in this conversation (until /new). There is no
     *  persistent "always" scope any more — the blacklist (Settings → Tool approvals) is where
     *  a tool stops asking for good. */
    enum class ApprovalScope { Once, ChatScope }

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
        scope: ApprovalScope = ApprovalScope.Once,
        toolName: String? = null,
    ) {
        val session = getOrCreateSession(conversationId)
        val convMutex = mutexFor(conversationId)

        // Snapshot the prior generation job BEFORE the appScope.launch below replaces it
        // via setJob. session.setJob runs synchronously after launch returns; the launched
        // body is dispatched and runs LATER (Dispatchers.Main posts to the looper). So
        // calling session.getJob() inside the body would return THIS very job — and
        // cancelAndJoin would self-cancel the resume coroutine: saveConversation's first
        // suspend then throws CancellationException, the tool stays Pending, and the
        // generation never resumes. The YOLO toggle masked this because auto-approval
        // skips the Pending → handleToolApproval path entirely.
        val priorGenerationJob = session.getJob()

        // Commit the "allow for this chat" grant on a NonCancellable scope BEFORE the
        // cancellable mutation block: a rapid second tap would otherwise cancel the first job
        // and silently drop the in-memory grant while the user believes they granted it.
        if (approved && toolName != null && scope == ApprovalScope.ChatScope) {
            appScope.launch(NonCancellable) {
                runCatching {
                    me.rerere.rikkalaw.data.ai.tools
                        .ToolApprovalAllowList.grantForChat(conversationId, toolName)
                }.onFailure { Log.w(TAG, "approval grant write failed", it) }
            }
        }

        val releaseForegroundWork = foregroundWorkTracker.acquire()
        val job = appScope.launch {
            // Batch E — set only when this call actually moved the pending tool to a decision,
            // so a stale double-tap cannot flip a mission out of WAITING_APPROVAL.
            var approvalApplied = false
            try {
                awaitForegroundWorkReady()
                convMutex.withLock {
                    // Hydrate from disk if the in-memory session is empty (post-restart
                    // path). Without this, the snapshot read below sees an empty
                    // Conversation and the saveConversation downstream OVERWRITES the
                    // persisted Pending tool with empty content — silent data loss.
                    ensureHydrated(conversationId)

                    afterPreviousGeneration(priorGenerationJob) {
                        val conversation = session.state.value
                        // Ignore double taps and stale approvals for completed or inactive tools.
                        if (conversation.currentMessages.none { message ->
                                message.getTools().any { it.toolCallId == toolCallId && it.isPending }
                            }) return@afterPreviousGeneration
                        val newApprovalState = when {
                            answer != null -> ToolApprovalState.Answered(answer)
                            approved -> ToolApprovalState.Approved
                            else -> ToolApprovalState.Denied(reason)
                        }

                        // Update the tool approval state on the SPECIFIC tool that was
                        // approved (already confirmed Pending above).
                        val updatedNodes = conversation.messageNodes.map { node ->
                            node.copy(
                                messages = node.messages.map { msg ->
                                    msg.copy(
                                        parts = msg.parts.map { part ->
                                            if (part is UIMessagePart.Tool && part.toolCallId == toolCallId) {
                                                part.copy(approvalState = newApprovalState)
                                            } else part
                                        }
                                    )
                                }
                            )
                        }
                        val updatedConversation = conversation.copy(messageNodes = updatedNodes)
                        saveConversation(conversationId, updatedConversation)
                        approvalApplied = true
                    }
                }
                // Approval E — the approval is decided: if the mission round was parked as
                // WAITING_APPROVAL, put it back to RUNNING before generation resumes.
                if (approvalApplied) {
                    runCatching { missionEngine.onApprovalResolved(conversationId.toString()) }
                }
                // Outside the mutex: kick off the resume generation if no tools remain pending.
                // (handleMessageComplete is a long-running flow collect; holding the mutex
                // through generation would block every subsequent state mutation for the turn.)
                val pendingNow = session.state.value.messageNodes.any { node ->
                    node.currentMessage.parts.any { part ->
                        part is UIMessagePart.Tool && part.isPending
                    }
                }
                if (!pendingNow) {
                    handleMessageComplete(conversationId)
                }
                _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                session.messageQueue.pause()
                addError(e, conversationId, title = context.getString(R.string.error_title_tool_approval))
            } finally {
                releaseForegroundWork()
            }
        }

        session.setJob(job, cancelPrevious = false)
    }

    /** Outcome of [rerunTool]. [Failure.message] is a short, non-localized diagnostic
     *  meant to be interpolated into a localized wrapper string in the UI, matching
     *  DirectModeActionRunner.StepResult.Failed's error strings. */
    sealed class RerunToolResult {
        data object Success : RerunToolResult()
        data class Failure(val message: String) : RerunToolResult()
    }

    /**
     * Re-executes the already-executed [UIMessagePart.Tool] identified by [toolCallId] in
     * [conversationId] and replaces its output in place. Modeled on the two existing
     * outside-the-generation-loop precedents: tryFastPathRoute's tool lookup + execute
     * above, and DirectModeActionRunner's guard + 60s timeout wrapping.
     *
     * Refuses while a generation job is active for the conversation so this can't race the
     * normal loop's own read-modify-write of the same message (same class of race
     * handleToolApproval's priorGenerationJob comment documents).
     *
     * Runs on [appScope] rather than the caller's coroutine - like sendMessage,
     * handleToolApproval, and regenerateAtMessage - so the up-to-60s tool.execute() and the
     * persist step below survive the caller (the sheet's button scope) being cancelled by a
     * dismiss/navigate-away instead of losing the result silently.
     */
    suspend fun rerunTool(conversationId: Uuid, toolCallId: String): RerunToolResult =
        appScope.async { rerunToolInternal(conversationId, toolCallId) }.await()

    private suspend fun rerunToolInternal(conversationId: Uuid, toolCallId: String): RerunToolResult {
        val session = getOrCreateSession(conversationId)
        if (session.isGenerating) {
            return RerunToolResult.Failure("a generation is already running for this conversation")
        }
        // Pin the session for the rest of this function. handleToolApproval keeps its
        // session alive across its own async work by setting the generation job
        // (isGenerating implies isInUse); rerunTool must NOT do that - setting a job would
        // flip `loading`/`isGenerating` for the whole conversation just because a tool is
        // being re-run, hiding regenerate buttons and other rerun buttons for no reason.
        // acquire()/release() pins the same way addConversationReference does (refCount),
        // without touching isGenerating. Without this, the 5s idle-eviction timer
        // (ConversationSession.IDLE_TIMEOUT_MS) can remove the session out from under the
        // up-to-60s tool.execute() below the moment the user navigates away (that drops
        // ChatVM's reference), and the write-back at the end would silently land in a
        // freshly-recreated blank session instead. The fallback below still covers the
        // remaining edge case where the session is gone anyway (e.g. dropSession(), which
        // explicitly ignores refcount).
        session.acquire()
        try {
            // Only the fast lookup/validation below runs under the mutex - matching the
            // class doc's "persist boundaries only" contract. tool.execute() (up to 60s)
            // below runs UNLOCKED so a concurrent handleToolApproval/stopGeneration on this
            // conversation doesn't block on this rerun.
            val (toolPart, tool) = mutexFor(conversationId).withLock {
                // Re-resolve the session under the lock instead of trusting `session`
                // pinned above: dropSession() (e.g. /new) removes it from the map
                // regardless of refcount, so a racing caller could have dropped it and
                // had a fresh session recreated for the same conversationId while we
                // waited for this lock. Checking/reading through the stale object would
                // miss a generation that started on the replacement session.
                val liveSession = getOrCreateSession(conversationId)
                if (liveSession.isGenerating) {
                    return RerunToolResult.Failure("a generation is already running for this conversation")
                }

                ensureHydrated(conversationId)
                val conversation = liveSession.state.value
                val toolPart = findToolCallPart(conversation, toolCallId)
                    ?: return RerunToolResult.Failure("tool call not found")
                if (!toolPart.isExecuted) {
                    return RerunToolResult.Failure("tool has not completed its first run yet")
                }

                val hardlineReason = me.rerere.rikkalaw.runtime.tools.HardlineCommandGuard
                    .checkTool(toolPart.toolName, toolPart.input)
                if (hardlineReason != null) {
                    return RerunToolResult.Failure("blocked: $hardlineReason")
                }

                val settings = settingsStore.settingsFlow.first()
                val assistant = AssistantResolver.forConversation(settings, conversation.assistantId).assistant
                val model = resolveGenerationModel(settings, conversation)
                    ?: return RerunToolResult.Failure("no chat model selected")

                val tools = buildToolsForRerun(assistant, conversationId, conversation, model, settings)
                val tool = tools.firstOrNull { it.name == toolPart.toolName }
                    ?: return RerunToolResult.Failure("tool '${toolPart.toolName}' is not available")

                toolPart to tool
            }

            val startedAt = System.currentTimeMillis()
            val output = try {
                withTimeoutOrNull(60_000L) { tool.execute(toolPart.inputAsJson()) }
                    ?: return RerunToolResult.Failure("timed out after 60s")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.w(TAG, "rerunTool: tool=${toolPart.toolName} threw", t)
                return RerunToolResult.Failure("${t::class.simpleName}: ${t.message.orEmpty()}".take(500))
            }

            // Apply against the LATEST state, not the pre-execute snapshot captured above -
            // sendMessage/handleToolApproval etc. can mutate the conversation during the
            // up-to-60s tool.execute() call. updateConversationState's atomic
            // StateFlow.update re-applies replaceToolCallPart against whatever is current
            // at write time, so a concurrent write in the meantime isn't silently reverted
            // the way overwriting with this function's stale `conversation` snapshot would.
            var applied = false
            val toolReplacer: (UIMessagePart.Tool) -> UIMessagePart.Tool = {
                applied = true
                it.copy(output = output, executionStartedAt = startedAt)
            }
            val sessionStillTracked = mutexFor(conversationId).withLock {
                if (!sessions.containsKey(conversationId)) return@withLock false
                updateConversationState(conversationId) { current ->
                    replaceToolCallPart(current, toolCallId, toolReplacer)
                }
                true
            }
            if (sessionStillTracked) {
                if (!applied) {
                    return RerunToolResult.Failure("tool call not found")
                }
                // Re-resolve the session rather than reading through `session` pinned at
                // the top of this function: updateConversationState() above applied the
                // update to whatever session is CURRENTLY in the map, which can be a
                // different object than `session` if dropSession() replaced it
                // mid-execute. Saving the old object's state here would silently revert
                // the update just made.
                saveConversation(conversationId, getOrCreateSession(conversationId).state.value)
            } else {
                // The session is gone despite the pin above (e.g. an explicit
                // dropSession() elsewhere ignores refcount). updateConversationState
                // would silently recreate a blank one and drop this result into it, so
                // instead apply straight to the repository-loaded conversation and
                // persist it there - mirrors renameConversation's sync-memory-then-persist
                // rule - so a completed re-run is never discarded.
                val stored = conversationRepo.getConversationById(conversationId)
                    ?: return RerunToolResult.Failure("conversation no longer exists")
                val updated = replaceToolCallPart(stored, toolCallId, toolReplacer)
                if (!applied) {
                    return RerunToolResult.Failure("tool call not found")
                }
                saveConversation(conversationId, updated)
            }
            return RerunToolResult.Success
        } finally {
            session.release()
        }
    }

    /**
     * The mission a turn is executing for, or null for an ordinary chat. This is the gate for
     * `mission_report`: attaching it to a non-mission turn would let the model report progress
     * into an unrelated mission.
     *
     * The in-memory registry is authoritative and is written before a mission round is
     * dispatched (RunService.submit / resume, launcher). The repository fallback exists for a
     * round resumed from a checkpoint that never stamped its mission id; it is queried only
     * while a Mission run drives this conversation, so a normal chat costs no extra read.
     */
    private suspend fun missionIdForSignalTool(conversationId: Uuid): String? = runCatching {
        val registered = me.rerere.rikkalaw.service.mission.MissionSessions
            .missionIdFor(conversationId.toString())
        if (registered != null) return@runCatching registered
        val drivenByMission = me.rerere.rikkalaw.service.run.ConversationRunRegistry
            .kindFor(conversationId) == me.rerere.rikkalaw.data.agentrun.AgentRunKind.Mission.wire
        if (!drivenByMission) return@runCatching null
        val resolved = missionEngine.missionIdFor(conversationId.toString())
        if (resolved == null) {
            Log.w(TAG, "mission run on $conversationId has no mission binding; mission_report will be absent")
        }
        resolved
    }.getOrNull()

    /**
     * Builds the tool list available to [assistant] in [conversationId]/[conversation] for
     * [rerunTool], outside the generation loop. Mirrors the components handleMessageComplete's
     * inline tool assembly uses (local tools, workspace tools, skill tools, namespaced MCP
     * tools) rather than duplicating that list literal. Unlike that inline assembly, an
     * MCP server with an invalid name is simply skipped here (no addError/abort - a rerun
     * targeting such a tool just reports "not available" like any other missing tool, since
     * this path never sends tool schemas to a model).
     */
    private suspend fun buildToolsForRerun(
        assistant: Assistant,
        conversationId: Uuid,
        conversation: Conversation,
        model: Model,
        settings: Settings,
    ): List<Tool> = buildList {
        // P2-04 — a sub-agent run may carry its OWN tool surface ([SubAgentSurface]). For every
        // other conversation this is the `assistant` argument itself, so the list built below is
        // exactly what it was before.
        val surfaceAssistant = me.rerere.rikkalaw.subagent.SubAgentSurface
            .assistantFor(conversationId) ?: assistant
        if (surfaceAssistant.enableWebSearch) {
            addAll(createSearchTools(settings))
        }
        // T-04 / (4) + T-09 / (8) - the rebuild path (regenerate) must offer the SAME tool
        // surface as the first pass, otherwise the subagent_dispatch definition would
        // silently lose its `include_recent_turns` / `tools` parameters on a re-run.
        me.rerere.rikkalaw.subagent.SubAgentDispatchProfileRules
            .setLiveDispatchProfile(settingsStore.settingsFlow.first().subAgentDispatchProfile)
        addAll(
            ToolSurfaceResolver.resolve(
                localTools = localTools,
                assistant = surfaceAssistant,
                context = ToolSurfaceResolver.chatContext(
                    assistant = surfaceAssistant,
                    conversationId = conversationId,
                    model = model,
                    isHeadless = me.rerere.rikkalaw.data.ai.tools.HeadlessConversations.isHeadless(conversationId),
                    appPlaybook = coldMemoryPlaybookReader(surfaceAssistant),
                ),
            )
        )
        addAll(workspaceToolsForTurn(surfaceAssistant, conversationId, conversation.workspaceCwd))
        // T-06 / (7) - cold memory (Markdown knowledge base). Same on both build paths so a
        // regenerate sees the surface the first pass had. Off unless enabled AND configured.
        addAll(createColdMemoryToolsIfConfigured(surfaceAssistant))
        // The recovery path for a truncated tool result. Unconditional and on BOTH assembly
        // paths, for the same reason cold memory is: a regenerate must see the surface the
        // first pass had, and a truncation notice is useless if the reader is missing.
        addAll(createToolOutputReadTools())
        // P4 — the file library's search, on both build paths so a regenerate sees the surface the
        // first pass had. Off unless enabled AND configured.
        addAll(createLibraryToolsIfConfigured(surfaceAssistant))
        // The read path for records past the injection budget. Same switch as `memory_tool`:
        // an assistant with memory off should not be searching what it does not write.
        if (surfaceAssistant.enableMemory) {
            add(
                buildMemoryLookupTool { query, limit ->
                    memoryLookup.search(
                        assistantId = surfaceAssistant.id.toString(),
                        memoryScopeId = if (surfaceAssistant.useGlobalMemory) {
                            MemoryRepository.GLOBAL_MEMORY_ID
                        } else {
                            surfaceAssistant.id.toString()
                        },
                        query = query,
                        limit = limit,
                    )
                }
            )
        }
        // P6 — parallel child runs (inert unless the model fans work out).
        // Registered only on a user-facing conversation. This used to be unconditional — headless
        // mission rounds and every child they spawn (`headless = true`) got it too, with no
        // approval, no depth cap and no budget: an unapproved fork bomb that also bypassed the
        // sub-agent surface. A frozen surface means we are already inside a delegated child.
        if (!HeadlessConversations.isHeadless(conversationId) &&
            me.rerere.rikkalaw.subagent.SubAgentSurface.frozenFor(conversationId) == null &&
            // When the user turns off "Subagent Dispatch" (NEVER), subagent_run is not registered; mission_dispatch
            // They are parallel versions of the same thing, and they must disappear together, otherwise the switch is not turned off.
            settings.subAgentDispatchProfile != me.rerere.rikkalaw.subagent.SubAgentDispatchProfile.NEVER
        ) {
            addAll(
                createMissionDispatchTools(
                    orchestrator = runOrchestrator,
                    defaultAssistantId = surfaceAssistant.id,
                    conversationId = conversationId,
                    missionIdProvider = { runCatching { missionEngine.missionIdFor(conversationId.toString()) }.getOrNull() },
                    definitions = localTools.expertDefinitionsBlocking(),
                    parentAssistant = surfaceAssistant,
                )
            )
        }
        // Batch A — mission_report: the task-mode signal tool. Attached only inside a mission
        // execution session; inert everywhere else, mirroring mission_dispatch's registration
        // shape so the regenerate path sees the same surface the first pass had. The report
        // lambda persists the signal as a NOTE event the MissionSupervisor consumes.
        // Resolved once per turn; null on an ordinary chat, which is what keeps the signal
        // tool off the surface there.
        val missionIdForReport = missionIdForSignalTool(conversationId)
        if (missionIdForReport != null) {
            add(
                buildMissionReportTool { status, note, goals ->
                    runCatching {
                        missionEngine.reportSignal(
                            conversationId = conversationId.toString(),
                            runId = me.rerere.rikkalaw.service.run.ConversationRunRegistry.runIdFor(conversationId),
                            status = status,
                            note = note,
                            missionId = missionIdForReport,
                            goals = goals,
                        )
                    }
                    when (status) {
                        "done" -> "Recorded: The task completion signal has been reported, and the system will perform completion processing and notify the user."
                        "blocked" -> "Recorded: The task blocking has been reported and the user will receive a notification."
                        else -> "Recorded: Progress has been written to the task timeline."
                    }
                }
            )
        }
        // Model-initiated missions. Outside a mission round only, so a running mission cannot
        // spawn missions recursively; the tool itself asks for approval before spending tokens
        // after this turn ends.
        if (settings.allowModelMissionCreation &&
            missionIdForReport == null &&
            !me.rerere.rikkalaw.data.ai.tools.HeadlessConversations.isHeadless(conversationId)
        ) {
            val creation = runCatching { missionCreationProvider() }.getOrNull()
            if (creation != null) {
                add(
                    createMissionCreateTool(
                        creation = creation,
                        assistantId = surfaceAssistant.id,
                        workspaceId = surfaceAssistant.workspaceId?.toString(),
                    )
                )
            }
        }
        // P5 — history search. Registered here rather than in ChatToolFactory because that
        // factory's createTools has no callers in the repository: the model never actually had
        // this tool in the chat path. Gated on the same flag the static recent-chats reference
        // uses, so turning that off still means "the assistant does not look at old chats".
        if (surfaceAssistant.enableRecentChatsReference) {
            addAll(
                createConversationTools(
                    conversationRepo = conversationRepo,
                    assistantId = surfaceAssistant.id,
                    conversationIndex = conversationIndex,
                )
            )
        }
        if (surfaceAssistant.enabledSkills.isNotEmpty()) {
            addAll(
                createSkillTools(
                    enabledSkills = surfaceAssistant.enabledSkills,
                    allSkills = skillManager.listSkills(),
                    skillManager = skillManager,
                    disabledSkills = SkillGroupRules.disabledSkillNames(settings.skillGroups),
                )
            )
        }
        // P2-04 — an inherited child (surfaceAssistant === assistant) keeps the global
        // current-assistant MCP resolution it has always used; only an explicitly surfaced child
        // resolves MCP against its own assistant.
        val mcpTools = if (surfaceAssistant === assistant) {
            mcpManager.getAllAvailableTools()
        } else {
            mcpManager.getAllAvailableTools(surfaceAssistant)
        }
        mcpTools.forEach { (serverId, serverName, mcpTool) ->
            val mcpToolName = me.rerere.rikkalaw.data.ai.mcp.buildMcpToolName(serverId, serverName, mcpTool.name)
            add(
                Tool(
                    name = mcpToolName,
                    description = mcpTool.description ?: "",
                    parameters = { mcpTool.inputSchema },
                    // mcp__* is on the non-waivable approval floor; see buildMcpTool above.
                    needsApproval = { true },
                    execute = { mcpManager.callTool(serverId, mcpTool.name, it.jsonObject) },
                )
            )
        }
        // T-09 / (8) - a sub-agent conversation sees its frozen, headless-safe surface; every
        // other conversation gets this exact list back by reference (apply is an identity when
        // the conversation was never frozen).
    }.let { me.rerere.rikkalaw.subagent.SubAgentSurface.apply(conversationId, it) }

    // ---- Processing message completion ----

    private suspend fun handleMessageComplete(
        conversationId: Uuid,
        messageRange: ClosedRange<Int>? = null,
        allowContextRetry: Boolean = true,
        // Model routing: when non-null, use this model instead of the
        // conversation/assistant/settings default. Set during a routed
        // fallback after the original model failed.
        overrideModelId: Uuid? = null,
        // Model routing: the set of model ids already tried (original +
        // previously-routed). Prevents infinite routing loops.
        routeAttempts: Set<Uuid> = emptySet(),
        // Model routing: when true, append a synthetic user instruction so the
        // (routed) model continues from the partial assistant text left by the
        // failed generation, instead of starting over.
        continuationFromPartial: Boolean = false,
    ) {
        // A generation is one "turn" for read_window_tree's snapshot: within it a re-read can be
        // answered with "unchanged" or a delta, but a diff never spans two turns — so a model
        // coming back to a screen (possibly after a compaction) always gets the whole tree.
        me.rerere.rikkalaw.data.ai.tools.local.TreeSnapshotCache.clear()
        val settings = settingsStore.settingsFlow.first()
        // Resolve the assistant from this conversation's own assistantId — the global
        // current-assistant pointer can have moved if the user switched assistants while
        // this generation was queued (multi-assistant crosstalk). Everything downstream
        // (model, memories, tools, sender name) keys off this resolved assistant.
        val initialConversation = getConversationFlow(conversationId).value
        val assistant = AssistantResolver.forConversation(
            assistants = settings.assistants,
            conversationAssistantId = initialConversation.assistantId,
            currentAssistantId = settings.assistantId,
        ).assistant
        val model = resolveGenerationModel(settings, initialConversation, overrideModelId)
            ?: throw IllegalStateException(
                "No chat model selected. Pick one in Settings → Default models, or send /model in Telegram."
            )
        // Defence against an upstream-Settings bug where disabling all providers can leave
        // the assistant's chatModelId pointing at a model whose provider has enabled=false:
        // the model lookup walks every provider regardless of state, so without this gate
        // inference fires (and bills) against the "disabled" provider's API key. Surface
        // the disabled state clearly instead of silently spending tokens.
        val resolvedProvider = model.findProvider(settings.providers)
        if (resolvedProvider == null) {
            throw IllegalStateException(
                "Selected model '${model.displayName.ifBlank { model.modelId }}' has no matching provider. " +
                    "Pick a different model in Settings or with /model."
            )
        }
        if (!resolvedProvider.enabled) {
            throw IllegalStateException(
                "Provider '${resolvedProvider.name}' is disabled — refusing to send. " +
                    "Re-enable it in Settings → Providers, or pick a different model with /model."
            )
        }

        val senderName = if (assistant.useAssistantAvatar) {
            assistant.name.ifEmpty { context.getString(R.string.assistant_page_default_assistant) }
        } else {
            model.displayName
        }
        val useExternalWebSearch = shouldUseExternalWebSearch(assistant, model)

        val generationResult = runCatching {
            // reset suggestions
            updateConversation(conversationId, initialConversation.copy(chatSuggestions = emptyList()))

            // Tools the assistant has enabled that this model will never see. The gate lives in
            // the provider (the `tools` array is only emitted for a model marked as supporting
            // them), so the request goes out with no tools at all and the model has to improvise —
            // which is how you end up with raw tool-call markup in the chat bubble and nothing
            // pointing at the model setting three screens away. The old condition only looked at
            // MCP servers and external web search, so an assistant whose tools are all on-device
            // got no warning at all.
            
            // Deliberately once per conversation: every non-gated local-tool group is on
            // unconditionally (see LocalToolGates), so nearly every assistant has something to
            // advertise, and an unguarded warning would fire on every single turn.
            if (!model.abilities.contains(ModelAbility.TOOL)) {
                val advertisesTools = useExternalWebSearch ||
                    mcpManager.getAllAvailableTools().isNotEmpty() ||
                    LocalToolGates.effective(assistant.localTools).isNotEmpty()
                if (advertisesTools && toolUnavailableWarned.add(conversationId)) {
                    addError(
                        IllegalStateException(context.getString(R.string.tools_warning)),
                        conversationId,
                        title = context.getString(R.string.error_title_tool_unavailable)
                    )
                }
            }

            // check invalid messages
            checkInvalidMessages(conversationId)
            val conversation = getConversationFlow(conversationId).value

            try {
                chatToolFactory.validateMcpServerNames()
            } catch (error: InvalidMcpServerNamesException) {
                sessions[conversationId]?.messageQueue?.pause()
                addError(
                    error = IllegalStateException(
                        context.getString(
                            R.string.error_mcp_invalid_server_name,
                            error.names.joinToString(", "),
                        )
                    ),
                    conversationId = conversationId,
                )
                return
            }

            // start generating
            val session = getOrCreateSession(conversationId)
            var compactedMessageView = if (messageRange == null) {
                prepareMessagesForGeneration(
                    conversation = conversation,
                    settings = settings,
                    assistant = assistant,
                    model = model,
                    processingStatus = session.processingStatus,
                )
            } else {
                // Regenerating an assistant message: request the compacted view clipped to this
                // range so the request matches what a normal turn would have sent, instead of
                // the full raw history (RC1). loadCompactedMessageView resolves and, if stale,
                // clears the stored compaction exactly as the normal path does - reused here
                // rather than duplicated.
                ContextCompactionView.buildForRange(
                    conversation = conversation,
                    compaction = loadCompactedMessageView(conversation).compaction,
                    endExclusive = messageRange.endInclusive + 1,
                )
            }
            val messagesForGeneration = if (messageRange != null) {
                compactedMessageView?.messages
                    ?: conversation.currentMessages.subList(
                        messageRange.start,
                        messageRange.endInclusive + 1,
                    )
            } else {
                compactedMessageView!!.messages
            }
            // P3-03 — what the user actually asked for. It decides which tools this turn is
            // handed without the model having to go looking for them, which is the difference
            // between progressive tool mode being usable and being one round trip away from every
            // tool. The last user message, not the last message: after a tool call the newest
            // message is a result, and the intent still lives in the request it answered.
            val lastUserText = messagesForGeneration
                .lastOrNull { it.role == MessageRole.USER }
                ?.toText()
                .orEmpty()
            // The catalogue surface below is a per-turn snapshot on purpose: the semantic guess
            // must not drift halfway through a turn, and re-ranking (which embeds the user) on
            // every step would be work for nothing. Explicit activation is a different promise —
            // a tool the model opened with `tool_open` has to be callable right away, not on the
            // next user turn. So the *dynamic* half of the catalogue is handed to the loop as a
            // provider it re-reads on every step; the frozen half stays frozen. Assigned inside
            // the `tools = buildList { … }` argument below, which Kotlin evaluates before this
            // call — hence a `var` rather than a value.
            var liveCatalogueTools: (suspend () -> List<Tool>)? = null
            // P5 — the mission coordinate is resolved once per turn; the checkpoint lambda
            // below runs on every step and must stay a pure write. The in-memory registry is
            // checked first because a mission's first round can start before the mission row's
            // conversation_id is backfilled — a missing coordinate here would leave the
            // checkpoint unable to restore the mission binding after a process death.
            val checkpointMissionId = runCatching {
                me.rerere.rikkalaw.service.mission.MissionSessions.missionIdFor(conversationId.toString())
                    ?: missionEngine.missionIdFor(conversationId.toString())
            }.getOrNull()
            // Contextual Compression C Batch — the prompt gets only the records worth re-sending this turn,
            // ordered by kind and budgeted by MemoryInjectionRules. Everything stays stored; the
            // count that did not fit is passed along so the model knows the bank is bigger than
            // what it can see. A database failure here must not fail the turn: an empty memory
            // block is a degraded answer, not a lost conversation.
            val memoryInjection = runCatching {
                memoryRepository.getInjectableMemories(
                    assistantId = if (assistant.useGlobalMemory) {
                        MemoryRepository.GLOBAL_MEMORY_ID
                    } else {
                        assistant.id.toString()
                    },
                )
            }.getOrElse { error ->
                Log.w(TAG, "memory injection failed; sending no memories this turn", error)
                MemoryInjection(emptyList(), omitted = 0)
            }
            // The fact block is a separate, much smaller store than hot memory: triples that a
            // later pass could verify, with the history of what they superseded. Same failure
            // policy as memory — an empty block, never a failed turn.
            val factInjection = runCatching {
                factRepository.injectable(assistant.id.toString())
            }.getOrElse { error ->
                Log.w(TAG, "fact injection failed; sending no facts this turn", error)
                FactInjection(emptyList(), omitted = 0)
            }
            // The system prompt of the task session must point to the task workspace (the same account as the tool and acceptance).
            val missionWorkspaceIdForContext = runCatching {
                missionEngine.workspaceIdFor(conversationId.toString())
            }.getOrNull()
            generationLoop.generateText(
                settings = settings.toLoopSettings(),
                model = model,
                processingStatus = session.processingStatus,
                onCheckpoint = { checkpoint ->
                    val (scopeRunId, scopeKind) =
                        me.rerere.rikkalaw.service.run.ConversationRunRegistry
                            .checkpointScope(conversationId)
                    runCheckpointRepository.record(
                        runId = scopeRunId,
                        conversationId = conversationId.toString(),
                        missionId = checkpointMissionId,
                        kind = scopeKind,
                        phase = checkpoint.phase,
                        stepIndex = checkpoint.stepIndex,
                        messageCount = checkpoint.messageCount,
                        pendingToolCalls = checkpoint.pendingToolCallIds,
                    )
                },
                // Per-conversation tool-step cap: a sub-agent run registers its `max_trips`
                // here for exactly its own lifetime (see ConversationToolStepLimits); every
                // other conversation falls through to the global default, read live so a
                // settings change applies to the next turn.
                maxSteps = me.rerere.rikkalaw.runtime.limits.ConversationToolStepLimits
                    .get(conversation.id)
                    ?: me.rerere.rikkalaw.runtime.limits.ToolRuntimeLimits.maxToolSteps,
                // Read once per call so the surface that wrote the addendum (Telegram bot,
                // anything else) gets its runtime context into the system prompt without
                // having to plumb a parameter all the way through sendMessage. Returns null
                // for in-app conversations that didn't register one.
                systemAddendum = me.rerere.rikkalaw.data.ai.tools
                    .ConversationSystemAddendum.get(conversationId),
                isToolAutoApproved = { toolName ->
                    // Decision converged into PolicyEngine (P2). Semantics — same sources,
                    // same pure function, same evaluation order — documented in
                    // ToolApprovalPolicy. The HARDLINE command floor still blocks
                    // rm -rf / et al because GenerationLoop checks it before this.
                    policyEngine.shouldAutoApproveTool(conversationId, toolName)
                },
                onAfterToolExecution = { generatedMessages ->
                    if (messageRange != null || !autoCompactionEnabled(settings, conversationId)) {
                        null
                    } else {
                        val actualPromptTokens = generatedMessages.lastOrNull()?.usage
                            ?.promptTokens
                            ?.takeIf { it > 0 }
                        // The provider reports usage before tool execution. Estimate only the
                        // execution result appended afterwards so the threshold reflects the
                        // next request without turning automatic compaction into a preflight
                        // estimate of an otherwise unverified conversation.
                        val nextRequestTokens = ContextBudgetPlanner
                            .estimateInputTokens(generatedMessages)
                        val triggerTokens = automaticCompactionTriggerTokens(settings, model)
                        if (actualPromptTokens == null ||
                            triggerTokens == null ||
                            nextRequestTokens < triggerTokens
                        ) {
                            null
                        } else {
                            Log.i(
                                TAG,
                                "Actual prompt usage reached compaction threshold after tool execution: " +
                                    "$actualPromptTokens reported, $nextRequestTokens including tool results " +
                                    ">= $triggerTokens",
                            )
                            val compacted = prepareMessagesForGeneration(
                                conversation = getConversationFlow(conversationId).value,
                                settings = settings,
                                assistant = assistant,
                                model = model,
                                processingStatus = session.processingStatus,
                                force = true,
                            )
                            compacted.newlyCreatedAutoCompaction?.let { compaction ->
                                generatedMessages.lastOrNull()
                                    ?.takeIf { it.role == MessageRole.ASSISTANT }
                                    ?.let { sourceMessage ->
                                        attachAutomaticCompactionPresentation(
                                            conversationId = conversationId,
                                            messageId = sourceMessage.id,
                                            compaction = compaction,
                                        )
                                    }
                            }
                            compactedMessageView = compacted
                            compacted.messages
                        }
                    }
                },
                onBeforeModelRequest = {
                    awaitForegroundWorkReady()
                },
                onToolExecuted = { toolName, argsJson, outputJson ->
                    missionEngine.onToolExecuted(conversation.id.toString(), toolName, argsJson, outputJson)
                    // Batch I — PostToolUse: observation hook (lint/format check) does not block tool loop,
                    // If it fails, it will only go to the run journal; it will be read when the task is completed/handover.
                    appScope.launch {
                        runCatching {
                            missionToolHooks.after(conversation.id.toString(), toolName, outputJson)
                        }
                    }
                },
                // Batch I — PreToolUse: interception hook. The reason returned is not to execute the tool.
                beforeToolGate = { toolName, argsJson ->
                    runCatching {
                        missionToolHooks.before(conversation.id.toString(), toolName, argsJson)
                    }.getOrNull()
                },
                // Batch E — a mission round that stops on a tool approval shows WAITING_APPROVAL
                // instead of RUNNING; onApprovalResolved (handleToolApproval) restores RUNNING.
                onAwaitingApproval = { toolName ->
                    missionEngine.onAwaitingApproval(conversation.id.toString(), toolName)
                },
                messages = messagesForGeneration,
                assistant = assistant.toLoopAssistant(),
                // App-level rules (tool discipline, files, verification, memory, missions). Stable
                // turn to turn, so it rides the cached prefix instead of the volatile tail.
                systemInjection = me.rerere.rikkalaw.runtime.SystemInjections.render(
                    settings.enabledSystemInjections,
                ),
                conversationId = conversationId,
                conversationSystemPrompt = conversation.customSystemPrompt,
                conversationModeInjectionIds = conversation.modeInjectionIds,
                conversationLorebookIds = conversation.lorebookIds,
                workspaceCwd = conversation.workspaceCwd,
                memories = memoryInjection.memories.map { it.toLoopMemory() },
                memoriesOmitted = memoryInjection.omitted,
                facts = factInjection.facts.map { fact ->
                    LoopFact(fact.subject, fact.predicate, fact.objectValue)
                },
                factsOmitted = factInjection.omitted,
                // P4 — transformers stay :app. The loop receives four closures over this
                // turn's TransformerContext instead of the transformer objects themselves.
                inputTransform = { msgs ->
                    msgs.transforms(
                        transformers = buildList {
                            addAll(inputTransformers)
                            add(templateTransformer)
                            add(workspaceReminderTransformer)
                            add(appEnvironmentTransformer)
                            add(autoRecallTransformer)
                            // Put at the end: The estimate is the final request context after the template/workspace has been injected into the boot
                            add(ContextBudgetReminderTransformer)
                        },
                        context = context,
                        model = model,
                        assistant = assistant,
                        settings = settings,
                        conversationModeInjectionIds = conversation.modeInjectionIds,
                        conversationLorebookIds = conversation.lorebookIds,
                        processingStatus = session.processingStatus,
                        workspaceCwd = conversation.workspaceCwd,
                        missionWorkspaceId = missionWorkspaceIdForContext,
                    )
                },
                outputTransform = { msgs ->
                    msgs.transforms(
                        transformers = outputTransformers,
                        context = context,
                        model = model,
                        assistant = assistant,
                        settings = settings,
                    )
                },
                outputVisualTransform = { msgs ->
                    msgs.visualTransforms(
                        transformers = outputTransformers,
                        context = context,
                        model = model,
                        assistant = assistant,
                        settings = settings,
                    )
                },
                outputFinishTransform = { msgs ->
                    msgs.onGenerationFinish(
                        transformers = outputTransformers,
                        context = context,
                        model = model,
                        assistant = assistant,
                        settings = settings,
                    )
                },
                tools = buildList {
                    // Synchronise the live dispatch profile (fixes #291) before tool resolution so
                    // subagent_dispatch is registered when the profile != NEVER.
                    // generateText was the missing third call site (fast-path and
                    // buildToolsForRerun already do this).
                    me.rerere.rikkalaw.subagent.SubAgentDispatchProfileRules
                        .setLiveDispatchProfile(settings.subAgentDispatchProfile)
                    // P2-04 — the child's own tool surface when this conversation is a sub-agent
                    // run that has one; otherwise this is the resolved assistant itself.
                    val surfaceAssistant = me.rerere.rikkalaw.subagent.SubAgentSurface
                        .assistantFor(conversationId) ?: assistant
                    if (useExternalWebSearch) {
                        addAll(createSearchTools(settings))
                    }
                    // The caller context tells context-aware tools (subagent_dispatch
                    // recursion guard, workflow_create authoring-id) who is calling.
                    // isHeadless is read from HeadlessConversations — true iff this is a
                    // cron / sub-agent / workflow / external-automation flow.
                    val localSurface = ToolSurfaceResolver.resolve(
                        localTools = localTools,
                        assistant = surfaceAssistant,
                        context = ToolSurfaceResolver.chatContext(
                            assistant = surfaceAssistant,
                            conversationId = conversationId,
                            model = model,
                            isHeadless = me.rerere.rikkalaw.data.ai.tools.HeadlessConversations
                                .isHeadless(conversationId),
                            appPlaybook = coldMemoryPlaybookReader(surfaceAssistant),
                        ),
                    )
                    // P3-03 — that resolved face is not attached. It becomes the bulk of the
                    // catalogue instead, offered through `tool_search` / `tool_open`. Resolved
                    // once, here, so nothing can be activated that the assistant's own tool
                    // options did not already allow. There is no other mode: nothing attaches the
                    // whole surface, which is what makes the embedding model a prerequisite rather
                    // than an enhancement.
                    addAll(workspaceToolsForTurn(surfaceAssistant, conversationId, conversation.workspaceCwd))
                    // T-06 / (7) - cold memory, mirroring the regenerate path above.
                    addAll(createColdMemoryToolsIfConfigured(surfaceAssistant))
                    // The recovery path for a truncated tool result, mirrored from the
                    // regenerate path above so both surfaces are identical.
                    addAll(createToolOutputReadTools())
                    // The app's operating manual, attached rather than catalogued: the CLIENT
                    // injection tells the model to consult it before calling a capability
                    // missing, and that instruction is worthless if reaching the guide first
                    // requires a search that may itself be unavailable (no embedding model).
                    add(rikkalawGuideTool())
        // P4 — the file library's search, on both build paths so a regenerate sees the surface the
        // first pass had. Off unless enabled AND configured.
        addAll(createLibraryToolsIfConfigured(surfaceAssistant))
        // The read path for records past the injection budget. Same switch as `memory_tool`:
        // an assistant with memory off should not be searching what it does not write.
        if (surfaceAssistant.enableMemory) {
            add(
                buildMemoryLookupTool { query, limit ->
                    memoryLookup.search(
                        assistantId = surfaceAssistant.id.toString(),
                        memoryScopeId = if (surfaceAssistant.useGlobalMemory) {
                            MemoryRepository.GLOBAL_MEMORY_ID
                        } else {
                            surfaceAssistant.id.toString()
                        },
                        query = query,
                        limit = limit,
                    )
                }
            )
        }
        // Registered only on a user-facing conversation. This used to be unconditional — headless
        // mission rounds and every child they spawn (`headless = true`) got it too, with no
        // approval, no depth cap and no budget: an unapproved fork bomb that also bypassed the
        // sub-agent surface. A frozen surface means we are already inside a delegated child.
        if (!HeadlessConversations.isHeadless(conversationId) &&
            me.rerere.rikkalaw.subagent.SubAgentSurface.frozenFor(conversationId) == null &&
            // When the user turns off "Subagent Dispatch" (NEVER), subagent_run is not registered; mission_dispatch
            // They are parallel versions of the same thing, and they must disappear together, otherwise the switch is not turned off.
            settings.subAgentDispatchProfile != me.rerere.rikkalaw.subagent.SubAgentDispatchProfile.NEVER
        ) {
            addAll(
                createMissionDispatchTools(
                    orchestrator = runOrchestrator,
                    defaultAssistantId = surfaceAssistant.id,
                    conversationId = conversationId,
                    missionIdProvider = { runCatching { missionEngine.missionIdFor(conversationId.toString()) }.getOrNull() },
                    definitions = localTools.expertDefinitionsBlocking(),
                    parentAssistant = surfaceAssistant,
                )
            )
        }
        // Batch A — mission_report, mirroring the regenerate path above so both build paths
        // expose the same surface. Inert outside mission execution sessions.
        // Resolved once per turn; null on an ordinary chat, which is what keeps the signal
        // tool off the surface there.
        val missionIdForReport = missionIdForSignalTool(conversationId)
        if (missionIdForReport != null) {
            add(
                buildMissionReportTool { status, note, goals ->
                    runCatching {
                        missionEngine.reportSignal(
                            conversationId = conversationId.toString(),
                            runId = me.rerere.rikkalaw.service.run.ConversationRunRegistry.runIdFor(conversationId),
                            status = status,
                            note = note,
                            missionId = missionIdForReport,
                            goals = goals,
                        )
                    }
                    when (status) {
                        "done" -> "Recorded: The task completion signal has been reported, and the system will perform completion processing and notify the user."
                        "blocked" -> "Recorded: The task blocking has been reported and the user will receive a notification."
                        else -> "Recorded: Progress has been written to the task timeline."
                    }
                }
            )
        }
        // Model-initiated missions. Outside a mission round only, so a running mission cannot
        // spawn missions recursively; the tool itself asks for approval before spending tokens
        // after this turn ends.
        if (settings.allowModelMissionCreation &&
            missionIdForReport == null &&
            !me.rerere.rikkalaw.data.ai.tools.HeadlessConversations.isHeadless(conversationId)
        ) {
            val creation = runCatching { missionCreationProvider() }.getOrNull()
            if (creation != null) {
                add(
                    createMissionCreateTool(
                        creation = creation,
                        assistantId = surfaceAssistant.id,
                        workspaceId = surfaceAssistant.workspaceId?.toString(),
                    )
                )
            }
        }
        // P5 — history search. Registered here rather than in ChatToolFactory because that
        // factory's createTools has no callers in the repository: the model never actually had
        // this tool in the chat path. Gated on the same flag the static recent-chats reference
        // uses, so turning that off still means "the assistant does not look at old chats".
        if (surfaceAssistant.enableRecentChatsReference) {
            addAll(
                createConversationTools(
                    conversationRepo = conversationRepo,
                    assistantId = surfaceAssistant.id,
                    conversationIndex = conversationIndex,
                )
            )
        }
                    // P3-04 — the skill face is BUILT here and attached below the catalogue
                    // branch, because what it *lists* depends on that same catalogue (what the user
                    // pinned, what the model opened, what this request retrieved).
                    // `visibleSkillNames` is the only value that crosses the boundary, and it stays
                    // null until the catalogue decides — the listing reads it lazily, so what it
                    // renders is always the decided value.
                    val allSkillsForSurface = if (surfaceAssistant.enabledSkills.isEmpty()) {
                        emptyList()
                    } else {
                        skillManager.listSkills()
                    }
                    val disabledSkills = SkillGroupRules.disabledSkillNames(settings.skillGroups)
                    val enabledSkillList = allSkillsForSurface
                        .filter { it.name in surfaceAssistant.enabledSkills && it.name !in disabledSkills }
                    var visibleSkillNames: Set<String>? = null
                    val skillTools = if (enabledSkillList.isEmpty()) {
                        emptyList()
                    } else {
                        createSkillTools(
                            enabledSkills = surfaceAssistant.enabledSkills,
                            allSkills = allSkillsForSurface,
                            skillManager = skillManager,
                            // Read by `systemPrompt`, which runs after the whole surface exists.
                            visibleSkillNames = { visibleSkillNames },
                            disabledSkills = disabledSkills,
                        )
                    }
                    val useSkillTool = skillTools.firstOrNull { it.name == "use_skill" }
                    if (surfaceAssistant.enableCompactContextTool) {
                        // T-02 / ② - model-initiated compaction. Reuses the manual compress
                        // pipeline end-to-end (see compactConversationFromTool) instead of
                        // re-implementing summarisation. Default OFF: when the flag is unset
                        // the tool list is byte-for-byte what it was before this change.
                        addAll(
                            buildCompactionTools(
                                onCompact = { instructions ->
                                    compactConversationFromTool(
                                        conversationId = conversationId,
                                        conversation = getConversationFlow(conversationId).value,
                                        settings = settings,
                                        model = model,
                                        instructions = instructions,
                                    )
                                },
                            )
                        )
                    }
                    // P2-04 — an inherited child (surfaceAssistant === assistant) keeps the
                    // global current-assistant MCP resolution; an explicitly surfaced child
                    // resolves MCP against its own assistant.
                    val allMcpTools = (if (surfaceAssistant === assistant) {
                        mcpManager.getAllAvailableTools()
                    } else {
                        mcpManager.getAllAvailableTools(surfaceAssistant)
                    }).also { allTools ->
                        // Upstream name validation: a server name that isn't pure
                        // English+digits would produce an invalid `mcp__<name>__tool`
                        // surface, so surface it as an error rather than emit a tool the
                        // model can't address.
                        val invalidNames = allTools
                            .map { it.second }
                            .distinct()
                            .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
                        if (invalidNames.isNotEmpty()) {
                            addError(
                                error = IllegalStateException(
                                    context.getString(
                                        R.string.error_mcp_invalid_server_name,
                                        invalidNames.joinToString(", ")
                                    )
                                ),
                                conversationId = conversationId,
                            )
                            return
                        }
                    }
                    // T-03 / (1) + P3-03 - progressive tool exposure over ONE catalogue: this
                    // assistant's local tools (deliberately not attached above) plus every MCP
                    // tool. MCP schemas are the expensive part of a surface — one entry per
                    // remote tool, all of them opaque to us — and a large local option list is
                    // not far behind, so both are replaced by the discovery pair plus whatever
                    // the turn actually needs. Workspace, skill and cold-memory tools stay
                    // directly attached: they are few, they are conditional already, and they
                    // are the ones a turn almost always needs.
                    // LocalTools.HIDDEN_TOOL_NAMES is deliberately NOT applied here: it hides
                    // a tool from the per-tool list UI (check_app_updates is the app's own
                    // update path, not a user capability), and a hidden row is not the same
                    // thing as an unreachable one. Filtering it would leave the app's own update
                    // tool with no path to the model at all, since this is now the only surface
                    // there is.
                    // P3-04 — the third source. A skill is instructions rather than a schema, so
                    // an activated skill name is never attached: it changes whether `use_skill`
                    // lists the skill, which is the only way the model can find it. Auto-load
                    // skills are left out because their bodies are inlined into the system
                    // prompt anyway — there is nothing about them to retrieve.
                    // Skills are catalogued so their names can be retrieved by the turn.
                    val skillEntries: List<ToolCatalogEntry> = useSkillTool?.let { skillTool ->
                        enabledSkillList
                            .filterNot { it.autoLoad }
                            .map { skill ->
                                ToolCatalogEntry(
                                    name = skill.name,
                                    summary = skill.description,
                                    source = ToolCatalogSource.SKILL,
                                    tool = skillTool,
                                )
                            }
                    }.orEmpty()
                    run {
                        val catalog = ToolCatalog(
                            // `rikkalaw_guide` is attached as a schema below instead of being
                            // catalogued: it is the entry point to the manual, so it must not
                            // need a search to reach. Cataloguing it as well would offer the
                            // model a second copy of the same name.
                            entries = localSurface.filterNot { it.name == RIKKALAW_GUIDE_TOOL_NAME }.map { tool ->
                                ToolCatalogEntry(
                                    name = tool.name,
                                    summary = LocalToolPalette.summarize(tool),
                                    source = ToolCatalogSource.LOCAL,
                                    tool = tool,
                                )
                            } + allMcpTools.map { (serverId, serverName, tool) ->
                                ToolCatalogEntry(
                                    name = me.rerere.rikkalaw.data.ai.mcp.buildMcpToolName(
                                        serverId = serverId,
                                        serverName = serverName,
                                        toolName = tool.name,
                                    ),
                                    summary = mcpCatalogSummary(tool),
                                    source = ToolCatalogSource.MCP,
                                    tool = buildMcpTool(serverId, serverName, tool),
                                )
                            } + skillEntries,
                        )
                        // P3-02 — warm this catalogue's vectors in the background. The model
                        // spends a whole round trip thinking before it calls `tool_search`, and by
                        // then the ranking is normally ready. A search that arrives before that
                        // waits a bounded moment rather than answering without vectors (see
                        // ToolVectorIndex.answer).
                        toolVectors.prewarm(catalog.entries)
                        val activation = toolActivationFor(conversationId)
                        // Drop names whose server/tool disappeared since the last turn so a
                        // stale activation can never attempt to inject a schema that no longer
                        // exists (which would 400 the request).
                        activation.retain(catalog.entries.mapTo(mutableSetOf()) { it.name })
                        // Ranking is by meaning, and the tool's own description says so.
                        val semanticSearch: suspend (String) -> ToolSearchAnswer = { query ->
                            toolVectors.answer(query, catalog)
                        }
                        addAll(
                            buildToolCatalogTools(
                                catalog = catalog,
                                activation = activation,
                                semanticSearch = semanticSearch,
                            )
                        )
                        // P3-03 - what this turn gets without asking: what the user pinned, what
                        // the model opened on purpose, and what the user's own words retrieved.
                        // Screen automation must not have to discover `take_screenshot` before it
                        // can see the screen. The ordering and the caps live in
                        // ToolRankFusion.attachedForTurn; an unrankable catalogue yields an empty
                        // ranking rather than a keyword guess, so such a turn carries only what was
                        // pinned or opened and reaches the rest through `tool_search`.
                        // What the user's own words retrieved. Without vectors this yields
                        // nothing, and the turn carries exactly what was pinned or opened.
                        val ranked = if (lastUserText.isNotBlank()) {
                            toolVectors.ranking(lastUserText, catalog)
                        } else {
                            emptyList()
                        }
                        val pinned = surfaceAssistant.pinnedToolNames
                        val opened = activation.active().toList()
                        fun isSkill(name: String) =
                            catalog.entry(name)?.source == ToolCatalogSource.SKILL

                        // Tools and skills are budgeted apart — see DEFAULT_TURN_SKILL_BUDGET. A
                        // skill never reaches `add` below; it only decides the `use_skill` listing.
                        val attachedTools = ToolRankFusion.attachOfSource(
                            ranked = ranked,
                            pinned = pinned,
                            activated = opened,
                            budget = ToolRankFusion.DEFAULT_TURN_TOOL_BUDGET,
                            isOfSource = { !isSkill(it) },
                        )
                        val attachedSkills = ToolRankFusion.attachOfSource(
                            ranked = ranked,
                            pinned = pinned,
                            activated = opened,
                            budget = ToolRankFusion.DEFAULT_TURN_SKILL_BUDGET,
                            isOfSource = { isSkill(it) },
                        )
                        // The listing shows what this turn retrieved.
                        visibleSkillNames = attachedSkills.toSet()
                        attachedTools.forEach { name ->
                            catalog.entry(name)?.let { entry -> add(entry.tool) }
                        }
                        // Live re-attachment — this is what makes `tool_open` immediate rather
                        // than one user turn away. Everything above stays a per-turn snapshot;
                        // this closure is re-read on every step of the turn and adds only what the
                        // model opened *after* the snapshot was taken, so a tool it just activated
                        // is callable on its very next step. Cost per step: a catalogue lookup and
                        // a set difference — no embedding (the ranking is frozen above), no MCP
                        // round trip, no new Tool objects.
                        // Asymmetric on purpose: a name released with `tool_close` cannot be
                        // un-sent from this turn's snapshot (it is already in the list), so it
                        // keeps working until the turn ends and is gone from the next turn's
                        // surface. Freeing the slot is immediate either way, which is the part
                        // that matters — it is what lets a full budget open something new.
                        val frozenNames = attachedTools.toSet()
                        liveCatalogueTools = {
                            val openedNow = activation.active().toList()
                            val toolsNow = ToolRankFusion.attachOfSource(
                                ranked = ranked,
                                pinned = pinned,
                                activated = openedNow,
                                budget = ToolRankFusion.DEFAULT_TURN_TOOL_BUDGET,
                                isOfSource = { !isSkill(it) },
                            )
                            val skillsNow = ToolRankFusion.attachOfSource(
                                ranked = ranked,
                                pinned = pinned,
                                activated = openedNow,
                                budget = ToolRankFusion.DEFAULT_TURN_SKILL_BUDGET,
                                isOfSource = { isSkill(it) },
                            )
                            // A skill opened or released mid-turn has to reach `use_skill`'s
                            // listing too. A full recompute from the live activation set, not a
                            // merge, so a name released with `tool_close` leaves the listing
                            // exactly as an opened one joins it; the listing reads it lazily,
                            // before the next request goes out.
                            visibleSkillNames = skillsNow.toSet()
                            // The same floor and allow-list the frozen half went through: a late
                            // activation must not widen a sub-agent run's surface.
                            me.rerere.rikkalaw.subagent.SubAgentSurface.apply(
                                conversationId,
                                toolsNow
                                    .filterNot { name -> name in frozenNames }
                                    .mapNotNull { name -> catalog.entry(name)?.tool },
                            )
                        }
                    }
                    // P3-04 — attached here, not above, so the listing it renders can already see
                    // what the catalogue decided. Empty in the ordinary case of no skills.
                    addAll(skillTools)
                }.let { me.rerere.rikkalaw.subagent.SubAgentSurface.apply(conversationId, it) },
                // The frozen surface above is authoritative: if it narrowed the list (a read-only
                // sub-agent), the loop must not add its write-capable memory tool back on top.
                injectMemoryTools = me.rerere.rikkalaw.subagent.SubAgentSurface
                    .frozenFor(conversationId) == null,
                // The dynamic half of the catalogue — null on any path that built no catalogue,
                // in which case the loop gets exactly the snapshot above.
                extraToolsProvider = { liveCatalogueTools?.invoke() ?: emptyList() },
                continuationFromPartial = continuationFromPartial,
            ).onCompletion { completionCause ->
                // There are still unconsumed interrupts at the end of the round (usually after the last chunk):
                // After normal completion, it will be converted into a normal queued message, and onGenerationFinished will be automatically dispatched without losing input;
                // If it is canceled (the user stops/the task is replaced), it is discarded, which is consistent with the semantics of stopGeneration.
                if (completionCause == null) {
                    ConversationSteers.drain(conversationId).forEach { leftover ->
                        getOrCreateSession(conversationId).messageQueue.enqueue(leftover.parts)
                    }
                } else {
                    ConversationSteers.clear(conversationId)
                }
                // Cancel Live Update notification
                cancelLiveUpdateNotification(conversationId)

                // It may have been canceled or ended unexpectedly, please update in full
                val updatedConversation = getConversationFlow(conversationId).value.copy(
                    messageNodes = getConversationFlow(conversationId).value.messageNodes.map { node ->
                        node.copy(messages = node.messages.map { it.finishReasoning() })
                    },
                    updateAt = Instant.now()
                )
                updateConversation(conversationId, updatedConversation)
                // The stream may end because it is waiting for approval, because the user
                // stopped it, or because transport failed. All three cases must leave the latest
                // partial assistant message and tool calls on disk.
                markStreamingPersistence(conversationId)
                // onCompletion also runs for cancellation. Keep this final write alive after a
                // user presses Stop so a cancelled job cannot discard its last partial chunk.
                withContext(NonCancellable) {
                    persistStreamingStateNow(conversationId, updateSearchIndex = true)
                }

                // A Pending tool is an intentional pause, not a completed response. Surface the
                // approval request when the UI is backgrounded so the foreground-service chip
                // disappearing is not mistaken for the turn finishing. Transport failures and
                // cancellation are reported by their existing error paths and must not emit a
                // misleading completion notification here.
                if (
                    completionCause == null &&
                    !isForeground.value &&
                    settings.displaySetting.enableNotificationOnMessageGeneration
                ) {
                    val pendingTool = updatedConversation.currentMessages
                        .asReversed()
                        .asSequence()
                        .flatMap { it.parts.asReversed().asSequence() }
                        .filterIsInstance<UIMessagePart.Tool>()
                        .firstOrNull { it.isPending }
                    if (pendingTool != null) {
                        sendToolApprovalRequiredNotification(
                            conversationId = conversationId,
                            senderName = senderName,
                            pendingTool = pendingTool,
                        )
                    } else {
                        sendGenerationDoneNotification(conversationId, senderName)
                    }
                }
            }.collect { chunk ->
                when (chunk) {
                    is GenerationChunk.Messages -> {
                        val currentConversation = getConversationFlow(conversationId).value
                        val updatedConversation = if (compactedMessageView?.compaction != null) {
                            ContextCompactionView.mergeGeneratedMessages(
                                conversation = currentConversation,
                                view = compactedMessageView,
                                generatedMessages = chunk.messages,
                            )
                        } else {
                            currentConversation.updateCurrentMessages(chunk.messages)
                        }
                        updateConversation(conversationId, updatedConversation, checkFiles = false)
                        markStreamingPersistence(conversationId)
                        persistStreamingStateIfDue(conversationId)

                        // Persist immediately when a tool transitions to "execution
                        // started but no output yet" — this writes the executionStartedAt
                        // breadcrumb to disk so a process kill mid-execute leaves a clear
                        // signal for the next replay (see GenerationLoop.kt's replay
                        // safety pass: Approved + executionStartedAt + empty → Denied
                        // interrupted_unknown_outcome). Without this, the marker stays in
                        // memory only and replay can't distinguish "freshly approved,
                        // never tried" from "interrupted mid-execute" → silent re-run.
                        val needsImmediatePersist = chunk.messages.lastOrNull()?.parts?.any { p ->
                            p is UIMessagePart.Tool &&
                                p.executionStartedAt != null &&
                                p.output.isEmpty() &&
                                p.approvalState is ToolApprovalState.Approved
                        } ?: false
                        if (needsImmediatePersist) {
                            persistStreamingStateNow(conversationId)
                        }

                        // Send Live Update notification if app is not in foreground
                        if (!isForeground.value && settings.displaySetting.enableNotificationOnMessageGeneration && settings.displaySetting.enableLiveUpdateNotification) {
                            sendLiveUpdateNotification(conversationId, chunk.messages, senderName)
                        }
                    }
                }
            }
        }

        val generationFailure = generationResult.exceptionOrNull()
        // Screen-automation experience memory: whatever the agent just did to an app is written
        // to that app's cold-memory playbook here, by the host — the model never has to remember
        // to do it. Best-effort and no-op unless cold memory is configured.
        flushAutomationPlaybook(assistant, conversationId)
        val lastMessage = getConversationFlow(conversationId).value.currentMessages.lastOrNull()
        // A tool round normally ends with an ASSISTANT message containing executed
        // tool calls. That message is still a valid point for a context-limit retry:
        // compact the conversation and retry after the tool results have been stored.
        val canRetryAfterContextLimit =
            lastMessage?.role != MessageRole.ASSISTANT ||
                lastMessage.getTools().any { it.isExecuted }
        if (
            allowContextRetry &&
            messageRange == null &&
            autoCompactionEnabled(settings, conversationId) &&
            generationFailure != null &&
            generationFailure.isContextLimitError() &&
            canRetryAfterContextLimit
        ) {
            // Some providers omit context_length metadata or reject requests because their
            // system/tool schema overhead is larger than the local estimate. Force one
            // compaction pass and retry the same user turn once before surfacing the provider
            // error. The partial-output guard above prevents duplicating an already-streamed
            // assistant response.
            val session = getOrCreateSession(conversationId)
            val forcedView = runCatching {
                prepareMessagesForGeneration(
                    conversation = getConversationFlow(conversationId).value,
                    settings = settings,
                    assistant = assistant,
                    model = model,
                    processingStatus = session.processingStatus,
                    force = true,
                    compactEntireContext = true,
                )
            }.onFailure {
                Log.w(TAG, "Context-limit retry compaction failed", it)
            }.getOrNull()
            if (forcedView?.compaction != null) {
                forcedView.newlyCreatedAutoCompaction?.let { compaction ->
                    getConversationFlow(conversationId).value.currentMessages
                        .lastOrNull { it.role == MessageRole.ASSISTANT }
                        ?.let { sourceMessage ->
                            attachAutomaticCompactionPresentation(
                                conversationId = conversationId,
                                messageId = sourceMessage.id,
                                compaction = compaction,
                            )
                        }
                }
                handleMessageComplete(
                    conversationId = conversationId,
                    messageRange = null,
                    allowContextRetry = false,
                )
                return
            }
        }

        // Retry status is transient. Clear it before surfacing the final result so a failed
        // stream does not leave the conversation stuck on “retrying” after the error card appears.
        getOrCreateSession(conversationId).processingStatus.value = null

        // Model routing: if the generation failed (not a cancellation, and
        // context-limit retry already had its chance above), try to route to
        // the next usable model in the user's favourites list. The original
        // model enters a 5-minute cooldown; it is silently restored on the
        // next user turn because routing only overrides this single attempt.
        if (
            messageRange == null &&
            generationFailure != null &&
            generationFailure !is CancellationException
        ) {
            val routeExclude = routeAttempts + model.id
            val routedModel = modelRouter.nextRouteCandidate(
                favorites = settings.favoriteModels,
                findModel = { id -> settings.findModelById(id) },
                isUsable = { m ->
                    m.id != DEFAULT_AUTO_MODEL_ID &&
                        m.findProvider(settings.providers)?.enabled == true
                },
                exclude = routeExclude,
            )
            if (routedModel != null) {
                modelRouter.putCooldown(model.id)
                Log.i(
                    TAG,
                    "handleMessageComplete: routing from '${model.displayName}' to " +
                        "'${routedModel.displayName}' (tried ${routeExclude.size} model(s))",
                )
                // If the failed generation left a partial assistant reply, ask
                // the new model to continue from it instead of starting over.
                val lastMsg = getConversationFlow(conversationId).value.currentMessages.lastOrNull()
                val needsContinuation = lastMsg != null &&
                    lastMsg.role == MessageRole.ASSISTANT &&
                    lastMsg.parts.none { it is UIMessagePart.ToolCall } &&
                    lastMsg.parts.any { it is UIMessagePart.Text && it.text.isNotBlank() }
                getOrCreateSession(conversationId).processingStatus.value =
                    context.getString(
                        R.string.chat_page_model_routing,
                        routedModel.displayName.ifBlank { routedModel.modelId },
                    )
                handleMessageComplete(
                    conversationId = conversationId,
                    messageRange = null,
                    allowContextRetry = false,
                    overrideModelId = routedModel.id,
                    routeAttempts = routeExclude,
                    continuationFromPartial = needsContinuation,
                )
                return
            }
        }

        generationResult.onFailure {
            if (it is CancellationException) throw it
            sessions[conversationId]?.messageQueue?.pause()

            // Cancel Live Update notification
            cancelLiveUpdateNotification(conversationId)

            // Persist the in-memory snapshot so the Auto/Pending → Denied transitions
            // GenerationLoop did inside its try/catch (the "generation_failed" recovery
            // path) survive a process restart. Without this, the failure path only
            // updates memory and the persisted DB row keeps the stale Pending state
            // forever — replay would re-run the loop against unrecoverable shape.
            runCatching {
                // A failed turn is always "stalled" (see isStalledTurn) - surface the continue
                // chip via the same chatSuggestions field generateSuggestion writes, so
                // ChatSuggestionsRow shows it even when enableSuggestion is off.
                val final = getConversationFlow(conversationId).value.copy(
                    chatSuggestions = listOf(context.getString(R.string.chat_suggestion_continue))
                )
                saveConversation(conversationId, final)
            }.onFailure { saveErr ->
                Log.w(TAG, "handleMessageComplete: failure-path save failed", saveErr)
            }

            it.printStackTrace()
            // This round is an "abnormal abort", not a "normal completion": let the run settlement be able to tell.
            generationFailures.merge(conversationId, 1L, Long::plus)
            addError(it, conversationId, title = context.getString(R.string.error_title_generation))
            Logging.log(TAG, "handleMessageComplete: $it")
            Logging.log(TAG, it.stackTraceToString())
        }.onSuccess {
            val finalConversation = getConversationFlow(conversationId).value

            if (isStalledTurn(succeeded = true, lastMessage = finalConversation.currentMessages.lastOrNull())) {
                // A stalled success (reasoning/tool-only turn) needs a way forward, not topic
                // suggestions - set the continue chip directly and skip generateSuggestion.
                saveConversation(
                    conversationId,
                    finalConversation.copy(
                        chatSuggestions = listOf(context.getString(R.string.chat_suggestion_continue))
                    )
                )
            } else {
                saveConversation(conversationId, finalConversation)
                launchAuxJob(conversationId, AuxJobKind.SUGGESTION) {
                    generateSuggestion(conversationId, finalConversation)
                }
            }

            // P5 — the turn that just finished should be searchable by the time the user asks
            // about it. Debounced inside, so a burst of messages costs one round rather than one
            // per message, and it only ever touches this conversation's slice of the index.
            conversationIndex.requestSyncOf(conversationId)

            launchAuxJob(conversationId, AuxJobKind.TITLE) {
                generateTitle(conversationId, finalConversation)
            }
        }
    }

    /**
     * Which workspace should be used this round: **The task session uses the task's own workspace**, and the rest are bound by the assistant.
     *
     * Task snapshots, hooks, machine acceptance (MissionAcceptanceVerifier), and product previews all click
     * `mission.workspaceId` search. But the tool screen only looks at `assistant.workspaceId`, so there are two mistakes:
     * When the assistant is not bound to a workspace, the task round does not have the workspace_* tool at all; when A is bound and the task is B, the model is in A
     * Read and write execution, system acceptance in B will never match.
     */
    /**
     * This round of workspace tools.
     *
     * Task snapshots, hooks, machine acceptance, and product previews are all searched by `mission.workspaceId`, so **task rounds
     * Locked in the task workspace**: Even if the assistant opens "all workspaces" at this time, the multi-target will not be passed on, otherwise the model will be in A
     * The work and system acceptance in B will never be correct. This switch is only propagated during non-task rounds.
     */
    private suspend fun workspaceToolsForTurn(
        assistant: Assistant,
        conversationId: Uuid,
        cwd: String?,
    ): List<Tool> {
        val missionWorkspaceId = runCatching { missionEngine.workspaceIdFor(conversationId.toString()) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        return createWorkspaceToolsForTurn(
            primaryWorkspaceId = missionWorkspaceId ?: assistant.workspaceId?.toString(),
            workspaceRepository = workspaceRepository,
            cwd = cwd,
            allWorkspaces = assistant.workspaceAll && missionWorkspaceId == null,
        )
    }

    /**
     * `tool_output_read` — the way back to a result the loop spilled.
     *
     * Attached unconditionally. It is read-only, needs no approval, and carries one small
     * schema, while the thing it exists for is unavoidable: the loop bounds every tool result
     * to its budget, so the recovery path must already be on the surface when the model reads
     * a truncation notice. A tool that only appeared on the next turn would hand the model a
     * file name it could not read during the turn that needed it.
     *
     * The directory is the app's own `tool_outputs/`, written by
     * `AndroidLoopHostBridge.spillToolOutput` through the same [ToolOutputRules] name, so the
     * reader can address exactly what the writer produced and nothing else.
     */
    private fun createToolOutputReadTools(): List<Tool> = buildToolOutputReadTool { fileName, offset, limitChars ->
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, FileFolders.TOOL_OUTPUTS)
                val file = File(dir, fileName)
                // Defence in depth: the rule already rejects separators, but a resolved path
                // escaping the directory must never be read even if that rule regresses.
                val rootPath = dir.canonicalPath + File.separator
                if (!file.canonicalPath.startsWith(rootPath)) return@runCatching null
                if (!file.isFile) return@runCatching null
                ToolOutputRules.slice(file.readText(), offset, limitChars)
            }.getOrNull()
        }
    }

    /**
     * T-06 / (7) - cold memory (Markdown knowledge base). Built only when the assistant turned
     * the feature on AND bound a workspace AND picked a directory inside it; otherwise this
     * returns an empty list and the tool surface is byte-for-byte what it was before T-06.
     *
     * The directory is read through WorkspaceRepository, NOT through the workspace shell tools:
     * cold memory is plain file IO, so it keeps working even when the workspace rootfs was
     * never installed (the `workspace_*` family deliberately requires a READY rootfs).
     */
    private suspend fun createColdMemoryToolsIfConfigured(assistant: Assistant): List<Tool> {
        if (!assistant.coldMemoryEnabled) return emptyList()
        val workspaceId = assistant.workspaceId?.toString() ?: return emptyList()
        val dir = ColdMemoryRules.normalizeDir(assistant.coldMemoryDir) ?: return emptyList()
        if (workspaceRepository.getById(workspaceId) == null) return emptyList()

        fun childPath(name: String): String = if (dir.isEmpty()) name else "$dir/$name"

        suspend fun readFile(path: String): String? = try {
            workspaceRepository.readText(workspaceId, path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "coldMemory: cannot read '$path': ${e.message}")
            null
        }

        val listMemoryDocs: suspend () -> List<ColdMemoryDoc> = {
            try {
                workspaceRepository.listFiles(workspaceId, WorkspaceStorageArea.FILES, dir)
                    .filter { !it.isDirectory }
                    .map { ColdMemoryDoc(it.name, it.sizeBytes) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The directory may not exist yet (cold memory is usable the moment a path
                // is picked; the first write creates it). Report an empty knowledge base
                // rather than failing the whole memory_index call.
                Log.d(TAG, "coldMemory: cannot list '$dir': ${e.message}")
                emptyList()
            }
        }

        val tools = buildColdMemoryTools(
            dirLabel = if (dir.isEmpty()) {
                ColdMemoryRules.WORKSPACE_PREFIX
            } else {
                "${ColdMemoryRules.WORKSPACE_PREFIX}/$dir"
            },
            listDocs = listMemoryDocs,
            readDoc = { name -> readFile(childPath(name)) },
            writeDoc = { name, content, append ->
                val path = childPath(name)
                val text = if (append) {
                    readFile(path).orEmpty() + content
                } else {
                    content
                }
                workspaceRepository.writeText(workspaceId, path, text, overwrite = true)
                ColdMemoryWriteResult(
                    fileName = name,
                    mode = if (append) "append" else "overwrite",
                    totalChars = text.length,
                )
            },
        ).toMutableList()

        // Semantic search joins the two exact-name tools. Registration does not depend on a model
        // being installed: the tool reports that state itself, which is how the model finds out to
        // fall back to memory_index rather than to stop looking for its notes.
        tools += buildMemorySearchTool(
            dirLabel = if (dir.isEmpty()) {
                ColdMemoryRules.WORKSPACE_PREFIX
            } else {
                "${ColdMemoryRules.WORKSPACE_PREFIX}/$dir"
            },
            search = { query, limit -> memoryIndex.search(workspaceId, dir, query, limit) },
        )

        val corpusImport = buildKnowledgeImportTools(
            dirLabel = if (dir.isEmpty()) {
                ColdMemoryRules.WORKSPACE_PREFIX
            } else {
                "${ColdMemoryRules.WORKSPACE_PREFIX}/$dir"
            },
            listSourceFiles = { source ->
                workspaceRepository.listFiles(workspaceId, WorkspaceStorageArea.FILES, source)
                    .filter { !it.isDirectory }
                    .map { KbSourceFile(path = it.path, name = it.name, sizeBytes = it.sizeBytes) }
            },
            readSource = { path ->
                try {
                    workspaceRepository.readText(workspaceId, path)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "corpus_import: cannot read '$path': ${e.message}")
                    null
                }
            },
            listKb = { listMemoryDocs().map { it.name } },
            writeKbDoc = { name, content ->
                try {
                    workspaceRepository.writeText(workspaceId, childPath(name), content, overwrite = true)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "corpus_import: cannot write '$name': ${e.message}")
                    false
                }
            },
        )

        return tools + corpusImport
    }

    /**
     * RikkaLaw P4 - the file library. Built only when the assistant turned it on AND bound a
     * workspace; otherwise this returns an empty list and the tool surface is byte-for-byte what
     * it was before P4.
     *
     * Registration does not depend on an embedding model being installed, for the same reason
     * `memory_search` does not: the tool reports that state itself, and a model that has been told
     * "semantic search is off, use find_files" behaves better than one that never saw the tool.
     *
     * The directory is read through WorkspaceRepository, like cold memory and unlike the
     * `workspace_*` family: the library keeps working when the rootfs was never installed.
     */
    private suspend fun createLibraryToolsIfConfigured(assistant: Assistant): List<Tool> {
        val dirLabel = libraryIndex.dirLabelOf(assistant) ?: return emptyList()
        val workspaceId = assistant.workspaceId?.toString() ?: return emptyList()
        if (workspaceRepository.getById(workspaceId) == null) return emptyList()
        return listOf(
            buildLibrarySearchTool(
                dirLabel = dirLabel,
                search = { query, limit -> libraryIndex.search(assistant, query, limit) },
            )
        )
    }

    /**
     * Screen-automation experience memory — the READ half of the per-app playbook.
     *
     * Returns a reader for one app's cold-memory playbook document (`app-<package>.md`), or `null`
     * when cold memory is off / unconfigured, in which case the screen tools add nothing. It
     * resolves the directory exactly like [createColdMemoryToolsIfConfigured], so a playbook is
     * always read from the same place the agent's `memory_write` persists it.
     */
    private suspend fun coldMemoryPlaybookReader(assistant: Assistant): (suspend (String) -> String?)? {
        if (!assistant.coldMemoryEnabled) return null
        val workspaceId = assistant.workspaceId?.toString() ?: return null
        val dir = ColdMemoryRules.normalizeDir(assistant.coldMemoryDir) ?: return null
        if (workspaceRepository.getById(workspaceId) == null) return null

        fun childPath(name: String): String = if (dir.isEmpty()) name else "$dir/$name"

        return { fileName ->
            try {
                workspaceRepository.readText(workspaceId, childPath(fileName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A missing (or unreadable) playbook is simply "no note yet".
                Log.d(TAG, "appPlaybook: cannot read '$fileName': ${e.message}")
                null
            }
        }
    }

    /**
     * Screen-automation experience memory — the WRITE half, and the **host** does it.
     *
     * The screen tools fed [AutomationRecorder] with what actually happened this turn (how the
     * app was entered, which selectors resolved, which missed). Here that is merged into the
     * app's cold-memory playbook, so recall works even on a model running without deep thinking
     * that never remembers to write anything itself. The observations live in a delimited block
     * ([AppPlaybookFile]), so prose the agent adds through `memory_write` is preserved untouched.
     *
     * Best-effort: failures are logged and swallowed, and it is a no-op unless cold memory is
     * configured. Observation state is drained first, so a retried turn cannot double-write.
     */
    private suspend fun flushAutomationPlaybook(assistant: Assistant, conversationId: Uuid) {
        // First determine "whether there is room to write these observations" and then drain. Writing it the other way round means: at the end of any round,
        // Take away all the observations. If this assistant does not open cold memory, just throw it away - the observations are gone, and other people's turns cannot be obtained.
        if (!assistant.coldMemoryEnabled) return
        val workspaceId = assistant.workspaceId?.toString() ?: return
        val dir = ColdMemoryRules.normalizeDir(assistant.coldMemoryDir) ?: return
        if (workspaceRepository.getById(workspaceId) == null) return
        val snapshots = AutomationRecorder.drain(scope = conversationId.toString())
        if (snapshots.isEmpty()) return

        for (snapshot in snapshots) {
            val fileName = AppPlaybookRules.fileNameFor(snapshot.packageName) ?: continue
            val path = if (dir.isEmpty()) fileName else "$dir/$fileName"
            runCatching {
                val existing = runCatching { workspaceRepository.readText(workspaceId, path) }
                    .getOrNull()
                    .orEmpty()
                val (prose, oldLines) = AppPlaybookFile.split(existing)
                workspaceRepository.writeText(
                    workspaceId,
                    path,
                    AppPlaybookFile.render(prose, AppPlaybookFile.mergeLines(oldLines, snapshot.lines)),
                    overwrite = true,
                )
            }.onFailure { e ->
                Log.d(TAG, "flushAutomationPlaybook($fileName) failed: ${e.message}")
            }
        }
    }

    // ---- Check for invalid messages ----

    private suspend fun checkInvalidMessages(conversationId: Uuid) {
        val conversation = getConversationFlow(conversationId).value
        var messagesNodes = conversation.messageNodes

        // Close unresolved Auto/Pending tools left by a killed process, but keep the assistant
        // message itself. Removing the whole node here made the recovered tool call disappear as
        // soon as the user sent a follow-up message, and the next request then appeared to have
        // no trace of the interrupted turn. Approved/Denied/Answered tools remain resumable and
        // are handled by GenerationLoop's normal replay path.
        messagesNodes = messagesNodes.map { node ->
            val currentMessage = node.currentMessage
            val hasUnresumableTool = currentMessage.getTools().any {
                !it.isExecuted && !it.approvalState.canResumeToolExecution()
            }
            if (!hasUnresumableTool) {
                node
            } else {
                val repairedMessage = currentMessage.finishPendingTools(::cancelToolByRecovery)
                node.copy(
                    messages = node.messages.map { message ->
                        if (message.id == currentMessage.id) repairedMessage else message
                    }
                )
            }
        }

        // update index
        messagesNodes = messagesNodes.map { node ->
            if (node.messages.isNotEmpty() && node.selectIndex !in node.messages.indices) {
                node.copy(selectIndex = 0)
            } else {
                node
            }
        }

        // Remove invalid messages
        messagesNodes = messagesNodes.filter { it.messages.isNotEmpty() }

        if (messagesNodes != conversation.messageNodes) {
            clearCompactionIfPrefixChanged(
                conversationId,
                before = conversation.messageNodes,
                after = messagesNodes,
                reason = "invalid message repair",
            )
            // Persist the repair before the model request starts. If the process is killed again
            // during the continuation, the historical tool call remains visible and replayable.
            saveConversation(conversationId, conversation.copy(messageNodes = messagesNodes))
        }
    }

    private fun cancelToolByUser(tool: UIMessagePart.Tool): UIMessagePart.Tool {
        return tool.copy(
            output = listOf(
                UIMessagePart.Text(
                    """{"status":"cancelled","error":"Generation cancelled by user before tool execution completed."}"""
                )
            )
        )
    }

    private fun cancelToolByRecovery(tool: UIMessagePart.Tool): UIMessagePart.Tool {
        return tool.copy(
            output = listOf(
                UIMessagePart.Text(
                    """{"status":"interrupted","error":"The previous generation ended before this tool completed. No tool execution was resumed automatically."}"""
                )
            ),
            approvalState = ToolApprovalState.Denied(
                "Previous generation interrupted before tool execution completed"
            )
        )
    }

    private suspend fun finishInterruptedPendingTools(conversationId: Uuid) {
        val currentConversation = getConversationFlow(conversationId).value
        val lastNode = currentConversation.messageNodes.lastOrNull() ?: return
        val lastMessage = lastNode.currentMessage
        val updatedMessage = lastMessage.finishPendingTools(::cancelToolByUser)
        if (updatedMessage == lastMessage) {
            return
        }

        // The newest user send can interrupt only the latest generation. Keep every older
        // node byte-for-byte intact so historical pending/failed tool records are not
        // rewritten as if the user cancelled them now.
        val updatedConversation = currentConversation.copy(
            messageNodes = currentConversation.messageNodes.dropLast(1) + lastNode.copy(
                messages = lastNode.messages.map { message ->
                    if (message.id == lastMessage.id) updatedMessage else message
                }
            )
        )
        saveConversation(conversationId, updatedConversation)
    }

    // ---- Generate title ----

    suspend fun generateTitle(
        conversationId: Uuid,
        conversation: Conversation,
        force: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val shouldGenerate = when {
            force -> true
            conversation.title.isBlank() -> true
            else -> false
        }
        if (!shouldGenerate) return@withContext

        val fallback = titleFallbackFrom(conversation.currentMessages)

        suspend fun applyTitle(title: String?) {
            if (title.isNullOrBlank()) return
            // After generation, the conversation may not be the latest, so it needs to be obtained again.
            conversationRepo.getConversationById(conversation.id)?.let {
                if (shouldWriteTitle(force, it.title)) {
                    saveConversation(conversationId, it.copy(title = title))
                }
            }
        }

        runCatching {
            val settings = settingsStore.settingsFlow.first()
            val model = settings.findModelById(settings.fastModelId)
                ?: run { applyTitle(fallback); return@runCatching }
            val provider = model.findProvider(settings.providers)
                ?: run { applyTitle(fallback); return@runCatching }
            // Same defence as handleLlmTurn: don't burn tokens on a disabled provider.
            if (!provider.enabled) {
                applyTitle(fallback)
                return@runCatching
            }

            val providerHandler = providerManager.getProviderByType(provider)
            val result = withContext(UsageCallContext(purpose = UsagePurpose.TITLE, conversationId = conversation.id.toString())) { providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(
                    UIMessage.user(
                        prompt = settings.titlePrompt.applyPlaceholders(
                            "locale" to Locale.getDefault().displayName,
                            "content" to conversation.currentMessages
                                .takeLast(4).joinToString("\n\n") { it.summaryAsText(maxLength = 500) })
                    ),
                ),
                params = backgroundTextGenerationParams(model, conversationId, settings.fastModelReasoningLevel),
            ) }

            applyTitle(result.message.toText().trim().ifBlank { fallback })
        }.onFailure {
            // Title generation is auxiliary — a failure here doesn't block the chat
            // and surfaces visibly as a blank conversation title in the list. Don't
            // push it onto the user-facing error stream: when the title model 429s,
            // the next message sees title.isBlank()==true, tries again, 429s again,
            // and the user gets a popup per message until they switch models. Match
            // the generateSuggestion pattern (log only) to keep the surface quiet.
            Log.w(TAG, "generateTitle failed", it)
            runCatching { applyTitle(fallback) }
                .onFailure { e -> Log.w(TAG, "generateTitle fallback apply failed", e) }
        }
    }

    // ---- Generate suggestions ----

    suspend fun generateSuggestion(
        conversationId: Uuid,
        conversation: Conversation,
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsStore.settingsFlow.first()
            if (!settings.enableSuggestion) return@runCatching
            val model = settings.findModelById(settings.fastModelId)
                ?: return@runCatching
            val provider = model.findProvider(settings.providers) ?: return@runCatching
            // Same defence as handleLlmTurn: don't burn tokens on a disabled provider.
            if (!provider.enabled) return@runCatching

            sessions[conversationId]?.let { session ->
                updateConversation(
                    conversationId,
                    session.state.value.copy(chatSuggestions = emptyList())
                )
            }

            val providerHandler = providerManager.getProviderByType(provider)
            val result = withContext(UsageCallContext(purpose = UsagePurpose.SUGGESTION, conversationId = conversationId.toString())) { providerHandler.generateText(
                providerSetting = provider,
                messages = listOf(
                    UIMessage.user(
                        settings.suggestionPrompt.applyPlaceholders(
                            "locale" to Locale.getDefault().displayName,
                            "content" to conversation.currentMessages
                                .takeLast(8).joinToString("\n\n") { it.summaryAsText(maxLength = 500) }),
                    )
                ),
                params = backgroundTextGenerationParams(model, conversationId, settings.fastModelReasoningLevel),
            ) }
            val suggestions =
                result.message.toText().split("\n").map { it.trim() }
                    .filter { it.isNotBlank() }

            val latestConversation = conversationRepo.getConversationById(conversationId)
                ?: sessions[conversationId]?.state?.value
                ?: conversation
            saveConversation(
                conversationId,
                latestConversation.copy(
                    chatSuggestions = suggestions.take(
                        10
                    )
                )
            )
        }.onFailure {
            // Suggestion generation is auxiliary — log only, don't push onto the
            // user-facing error stream (mirrors the generateTitle failure handling).
            Log.w(TAG, "generateSuggestion failed", it)
        }
    }

    // ---- Compress conversation history ----

    private suspend fun prepareMessagesForGeneration(
        conversation: Conversation,
        settings: Settings,
        assistant: Assistant,
        model: Model,
        processingStatus: MutableStateFlow<String?>,
        force: Boolean = false,
        compactEntireContext: Boolean = false,
    ): CompactedMessageView {
        var view = loadCompactedMessageView(conversation)
        if (!autoCompactionEnabled(settings, conversation.id)) {
            return if (view.compaction?.isAuto == true) {
                ContextCompactionView.build(conversation, null)
            } else {
                view
            }
        }

        // Automatic compaction is deliberately driven by provider-reported usage after a
        // tool result, or by an actual context-limit error. Do not estimate the history here
        // and compact before the model has had a chance to execute its tools.
        if (!force) return view

        Log.i(
            TAG,
            "Auto compaction starting for ${conversation.id}: " +
                "provider usage reached the configured threshold or context limit, " +
                "modelContext=${model.contextLength}",
        )
        processingStatus.value = context.getString(R.string.chat_page_compressing)
        try {
            var newlyCreatedAutoCompaction: ConversationCompaction? = null
            val compaction = compactionMutexFor(conversation.id).withLock {
                val latestConversation = getConversationFlow(conversation.id).value
                view = loadCompactedMessageView(latestConversation)
                // A previous compaction may already cover every raw message. This can
                // happen when the provider reports another boundary before a new message
                // is appended. There is no further source material to summarize, so keep
                // the existing summary and continue with the compacted request view.
                if (
                    view.compaction != null &&
                    view.rawTailStartIndex >= latestConversation.messageNodes.size
                ) {
                    Log.i(TAG, "Auto compaction skipped: no new raw messages after existing summary")
                    view.compaction
                } else {
                    val targetTokens = settings.getContextCompactionTargetTokens(
                        compactionContextLength(settings, model),
                    )
                    val triggerTokens = automaticCompactionTriggerTokens(settings, model)
                    // Choose the tail boundary so the post-compaction request already lands
                    // comfortably below the trigger, instead of accepting a tail that sits right
                    // at it and re-summarizing on the next turn (see COMPACTION_TAIL_BUDGET_PERCENT).
                    val maxTailTokens = triggerTokens?.let {
                        (it * COMPACTION_TAIL_BUDGET_PERCENT / 100 - targetTokens)
                            .coerceAtLeast(MIN_AUTOMATIC_TAIL_BUDGET_TOKENS)
                    }
                    val firstCompaction = recordAutoCompactionIfCreated(
                        createAutomaticCompaction(
                            conversation = latestConversation,
                            currentView = view,
                            settings = settings,
                            targetTokens = targetTokens,
                            // A provider-reported context overflow means the local estimate
                            // missed provider overhead (often a very large tool result or
                            // schema). Drop the raw tail for this recovery pass so the
                            // continuation cannot immediately submit the same oversized request
                            // again. The deterministic tool ledger and the prose summary
                            // preserve the completed execution history, while the original
                            // messages remain stored in the conversation.
                            keepRecentToolCalls = if (compactEntireContext) {
                                0
                            } else {
                                settings.autoCompactionKeepRecentToolCalls
                            },
                            maxTailTokens = maxTailTokens,
                        ),
                    ) { newlyCreatedAutoCompaction = it }
                    val firstView = firstCompaction?.let {
                        ContextCompactionView.build(latestConversation, it)
                    } ?: view
                    if (
                        triggerTokens != null &&
                        firstView.rawTailStartIndex < latestConversation.messageNodes.size &&
                        ContextBudgetPlanner.estimateContextTokens(firstView.messages) >= triggerTokens
                    ) {
                        Log.i(
                            TAG,
                            "Automatic compaction tail still exceeds threshold; compacting the full active context",
                        )
                        recordAutoCompactionIfCreated(
                            createAutomaticCompaction(
                                conversation = latestConversation,
                                currentView = firstView,
                                settings = settings,
                                targetTokens = targetTokens,
                                keepRecentToolCalls = 0,
                            ),
                        ) { newlyCreatedAutoCompaction = it } ?: firstView.compaction
                    } else {
                        firstCompaction ?: view.compaction
                    }
                }
            }
            val latestConversation = getConversationFlow(conversation.id).value
            return ContextCompactionView.build(latestConversation, compaction).copy(
                newlyCreatedAutoCompaction = newlyCreatedAutoCompaction,
            )
        } finally {
            processingStatus.value = null
        }
    }

    private suspend fun loadCompactedMessageView(conversation: Conversation): CompactedMessageView {
        val compaction = conversationRepo.getCompaction(conversation.id)
            ?: return CompactedMessageView(
                messages = conversation.currentMessages,
                compaction = null,
                rawTailStartIndex = 0,
            )
        val view = ContextCompactionView.build(conversation, compaction)
        if (view.compaction == null) {
            Log.w(
                TAG,
                "Compaction for ${conversation.id} no longer resolves " +
                    "(sourceEnd=${compaction.sourceEndNodeId}, tailStart=${compaction.tailStartNodeId}, " +
                    "nodes=${conversation.messageNodes.size}); clearing",
            )
            conversationRepo.clearCompaction(conversation.id)
        }
        return view
    }

    /**
     * Drops the stored compaction only when [after] no longer carries the compacted prefix
     * that [before] had. Mutations confined to the raw tail keep the compaction.
     */
    private suspend fun clearCompactionIfPrefixChanged(
        conversationId: Uuid,
        before: List<MessageNode>,
        after: List<MessageNode>,
        reason: String,
    ) {
        val compaction = conversationRepo.getCompaction(conversationId) ?: return
        if (ContextCompactionView.compactedPrefixUnchanged(compaction, before, after)) return
        Log.i(TAG, "Clearing compaction for $conversationId: compacted prefix changed ($reason)")
        conversationRepo.clearCompaction(conversationId)
    }

    /**
     * Returns the freshly created compaction, or `null` when the tail boundary did not
     * advance (a no-op -- see the check below). `null` lets callers tell a no-op apart from a
     * real compaction, which matters for [CompactedMessageView.newlyCreatedAutoCompaction]:
     * that field must stay unset for a no-op, or the UI attaches a "context compacted" card
     * for a compaction that never happened.
     */
    private suspend fun createAutomaticCompaction(
        conversation: Conversation,
        currentView: CompactedMessageView,
        settings: Settings,
        targetTokens: Int,
        keepRecentToolCalls: Int,
        maxTailTokens: Int? = null,
    ): ConversationCompaction? {
        if (conversation.messageNodes.size < 2) {
            throw IllegalStateException(context.getString(R.string.chat_page_compress_not_enough_messages))
        }

        val rawTailStartIndex = ContextCompactionPlanner.automaticTailStartIndex(
            messages = conversation.currentMessages,
            rawTailStartIndex = currentView.rawTailStartIndex,
            keepRecentToolCalls = keepRecentToolCalls,
            maxTailTokens = maxTailTokens,
        )

        // A subsequent compaction may legitimately consume the final raw tail message,
        // leaving the persisted summary as the only request-context prefix. The summary
        // entity uses a null tailStartNodeId to represent this boundary at messageNodes.size.
        if (rawTailStartIndex !in 1..conversation.messageNodes.size) {
            throw IllegalStateException(context.getString(R.string.chat_page_compress_not_enough_messages))
        }
        // The boundary can fail to advance even after the skip-guard one level up in
        // handleAutomaticCompaction (e.g. a provider-reported boundary racing a tool result
        // that has not been appended yet). That is a no-op, not a failure: keep the existing
        // compaction unchanged instead of aborting the whole turn with an exception that
        // propagates out of onAfterToolExecution. automaticCompactionNoOpResult still throws
        // when there is no existing compaction to fall back to -- unreachable in practice (it
        // would require rawTailStartIndex == 0 in a conversation that already passed the
        // messageNodes.size < 2 guard above), but the return type demands a decision. Return
        // null rather than that existing compaction: the caller cannot otherwise tell this
        // no-op apart from a freshly created compaction (see the kdoc above).
        if (rawTailStartIndex <= currentView.rawTailStartIndex) {
            Log.i(
                TAG,
                "Automatic compaction no-op for ${conversation.id}: rawTailStartIndex=$rawTailStartIndex " +
                    "did not advance past currentView.rawTailStartIndex=${currentView.rawTailStartIndex}",
            )
            automaticCompactionNoOpResult(currentView.compaction)
            return null
        }

        val messagesToCompress = buildList {
            currentView.compaction?.let { add(ContextCompactionView.summaryMessage(it)) }
            addAll(
                conversation.currentMessages.subList(
                    currentView.rawTailStartIndex,
                    rawTailStartIndex,
                )
            )
        }
        return generateAndStoreCompaction(
            conversation = conversation,
            settings = settings,
            messagesToCompress = messagesToCompress,
            rawTailStartIndex = rawTailStartIndex,
            additionalPrompt = "",
            targetTokens = targetTokens.coerceAtLeast(1),
            isAuto = true,
        )
    }

    /**
     * The token count at which automatic compaction fires. Both branches read the same window as
     * the reminder transformer (see [Settings.getEffectiveContextLength]); in PERCENT mode a window
     * nobody published now falls back to the registry entry instead of silently disabling
     * compaction, which is what `model.contextLength == null` used to do.
     */
    /**
     * Batch H - Compression switch is forced on in the task session.
     *
     * It is reasonable to turn off automatic compression in chat: users can see the context, are willing to organize it manually, and do not want to have history secretly rewritten.
     * Turning it off in the task is wrong: for a task that runs for 8 hours, the context will burst out of the window sooner or later, and the model will not notice this by itself;
     * It just starts losing details, duplicating work, and forgetting acceptance criteria in very long contexts. The task session is run by the system itself.
     * There is no one around to manually press - so here "task session" is regarded as the forced opening condition for compression.
     *
     
     * The cost is that "the first round when the process has just been restarted and has not been registered yet" may still follow the settings, but the next round will be normal.
     */
    private fun autoCompactionEnabled(
        settings: Settings,
        conversationId: Uuid,
    ): Boolean = settings.enableAutoCompaction ||
        me.rerere.rikkalaw.service.mission.MissionSessions
            .missionIdFor(conversationId.toString()) != null

    private fun automaticCompactionTriggerTokens(settings: Settings, model: Model): Int? =
        when (settings.autoCompactionThresholdMode) {
            AutoCompactionThresholdMode.PERCENT -> settings.getEffectiveContextLength(model)
                ?.takeIf { it > 0 }
                ?.let { length ->
                    (length.toLong() * settings.autoCompactionThresholdPercent
                        .coerceIn(5, 95) / 100L)
                        .coerceAtLeast(1L)
                        .toInt()
                }
            AutoCompactionThresholdMode.TOKENS ->
                (settings.autoCompactionThresholdTokensK
                    .coerceAtLeast(1)
                    .toLong() * 1_000L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt()
        }

    /**
     * Keep the persisted compaction summary request-only, but show the user the automatic
     * compression as an executed tool on the assistant message that triggered it.
     */
    private fun attachAutomaticCompactionPresentation(
        conversationId: Uuid,
        messageId: Uuid,
        compaction: ConversationCompaction,
    ) {
        updateConversationState(conversationId) { current ->
            ContextCompactionPresentation.attachToMessage(
                conversation = current,
                messageId = messageId,
                tool = ContextCompactionPresentation.createTool(compaction),
            )
        }
    }

    suspend fun compressConversation(
        conversationId: Uuid,
        conversation: Conversation,
        additionalPrompt: String,
        targetTokens: Int,
        keepRecentMessages: Int = 32
    ): Result<Unit> {
        val releaseForegroundWork = foregroundWorkTracker.acquire()
        return runCatching {
            awaitForegroundWorkReady()
            compactionMutexFor(conversationId).withLock {
                val latestConversation = getConversationFlow(conversationId).value
                    .takeIf { it.messageNodes.isNotEmpty() }
                    ?: conversation
                val allMessages = latestConversation.currentMessages
                if (allMessages.isEmpty()) {
                    throw IllegalStateException(
                        context.getString(R.string.chat_page_compress_not_enough_messages)
                    )
                }

                val currentView = loadCompactedMessageView(latestConversation)
                // The retained-message setting is an upper bound. If a short conversation has
                // fewer nodes than the requested tail but still overflowed because of a huge tool
                // result, compact every node instead of rejecting the manual operation.
                val requestedTailStart = if (keepRecentMessages in 1 until allMessages.size) {
                    allMessages.size - keepRecentMessages
                } else {
                    allMessages.size
                }
                // Existing compactions already cover the raw prefix. Advance their boundary only;
                // regenerating from all raw history is both needlessly expensive and can overflow
                // the compression model before it gets a chance to summarize anything.
                val rawTailStartIndex = maxOf(
                    currentView.rawTailStartIndex,
                    requestedTailStart,
                )
                val messagesToCompress = buildList {
                    currentView.compaction?.let { add(ContextCompactionView.summaryMessage(it)) }
                    addAll(
                        allMessages.subList(
                            currentView.rawTailStartIndex,
                            rawTailStartIndex,
                        )
                    )
                }

                generateAndStoreCompaction(
                    conversation = latestConversation,
                    settings = settingsStore.settingsFlow.first(),
                    messagesToCompress = messagesToCompress,
                    rawTailStartIndex = rawTailStartIndex,
                    additionalPrompt = additionalPrompt,
                    targetTokens = targetTokens.coerceAtLeast(1),
                    isAuto = false,
                )
                Unit
            }
        }.also {
            releaseForegroundWork()
        }
    }

    private suspend fun awaitForegroundWorkReady() {
        // Reassert the service for every model round. This is cheap when it is already running,
        // and recovers when an OEM reclaimed it between a tool result and the next request.
        ChatGenerationForegroundService.start(context)
        if (!ChatGenerationForegroundService.awaitReady()) {
            // Keep the operation usable on devices that reject FGS promotion, while making the
            // degraded path explicit in logs. Normal interactive sends wait only until the
            // service confirms startForeground() and wake-lock acquisition.
            Log.w(TAG, "Chat foreground service was not ready before work started")
        }
    }

    /**
     * Manual compression can outlive the chat screen. Keep it on [AppScope] so removing the
     * activity from recents does not cancel an in-progress multi-pass compression request.
     */
    fun compressConversationAsync(
        conversationId: Uuid,
        conversation: Conversation,
        additionalPrompt: String,
        targetTokens: Int,
        keepRecentMessages: Int = 32,
    ): Deferred<Result<Unit>> = appScope.async {
        compressConversation(
            conversationId = conversationId,
            conversation = conversation,
            additionalPrompt = additionalPrompt,
            targetTokens = targetTokens,
            keepRecentMessages = keepRecentMessages,
        ).onFailure {
            addError(
                it,
                conversationId = conversationId,
                title = context.getString(R.string.error_title_compress_conversation),
            )
        }
    }

    /**
     * T-02 / ② — model-initiated compaction, driven by the optional `compact_context` tool.
     *
     * A deliberately thin wrapper over [compressConversation] so the summarisation logic keeps
     * living in exactly one place ([generateAndStoreCompaction] → `ContextCompactionPlanner`).
     * Nothing here re-implements, re-prompts or post-processes the summary.
     *
     * Failure model: this runs inside a tool call, so expected failures (no compression model
     * configured, empty conversation) come back as `compacted = false` with a readable note
     * rather than as an exception — the model should learn why nothing happened and can decide
     * to continue. Only genuinely unexpected errors propagate; GenerationLoop turns those into a
     * `tool_failed` envelope. Cancellation is always rethrown so "user pressed stop" is not
     * mistaken for a compact failure.
     */
    private suspend fun compactConversationFromTool(
        conversationId: Uuid,
        conversation: Conversation,
        settings: Settings,
        model: Model,
        instructions: String?,
    ): CompactionToolResult {
        val targetTokens = settings.getContextCompactionTargetTokens(
            compactionContextLength(settings, model),
        )
        val viewBefore = loadCompactedMessageView(conversation)
        val tokensBefore = ContextBudgetPlanner.estimateContextTokens(viewBefore.messages)

        val result = compressConversation(
            conversationId = conversationId,
            conversation = conversation,
            additionalPrompt = instructions.orEmpty(),
            targetTokens = targetTokens,
            keepRecentMessages = COMPACTION_TOOL_KEEP_RECENT_MESSAGES,
        )
        result.exceptionOrNull()?.let { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(TAG, "compact_context: failed for $conversationId: ${error.message}")
            return CompactionToolResult(
                compacted = false,
                tokensBefore = tokensBefore,
                tokensAfter = tokensBefore,
                summaryChars = 0,
                note = "Compaction did not run (${error.message ?: error::class.simpleName}). " +
                    "The context is unchanged.",
            )
        }

        val latest = getConversationFlow(conversationId).value
        val tokensAfter = ContextBudgetPlanner.estimateContextTokens(
            loadCompactedMessageView(latest).messages,
        )
        val summaryChars = conversationRepo.getCompaction(conversationId)?.summary?.length ?: 0
        Log.i(
            TAG,
            "compact_context: $conversationId ${tokensBefore} -> ${tokensAfter} estimated tokens, " +
                "summary ${summaryChars} chars",
        )
        return CompactionToolResult(
            compacted = true,
            tokensBefore = tokensBefore,
            tokensAfter = tokensAfter,
            summaryChars = summaryChars,
            // Say this explicitly: the in-flight turn already holds its own copy of the
            // pre-compaction messages, so a model that immediately re-reads the "history"
            // would see the short version while this turn still sends the long one.
            note = "Compaction stored. It applies from the NEXT turn; this turn still carries the " +
                "raw history. Original messages remain stored and are not deleted.",
        )
    }

    /**
     * Compacts the conversation, then — off the critical path — turns that summary into durable
     * facts.
     *
     * The two are deliberately not one operation: the compaction is what the turn is waiting
     * for, while extraction is an enrichment that may take another minute, may fail, and may
     * legitimately find nothing. Coupling them would make every compaction as slow as its
     * weakest background call.
     */
    private suspend fun generateAndStoreCompaction(
        conversation: Conversation,
        settings: Settings,
        messagesToCompress: List<UIMessage>,
        rawTailStartIndex: Int,
        additionalPrompt: String,
        targetTokens: Int,
        isAuto: Boolean,
    ): ConversationCompaction {
        val compaction = summarizeAndStore(
            conversation = conversation,
            settings = settings,
            messagesToCompress = messagesToCompress,
            rawTailStartIndex = rawTailStartIndex,
            additionalPrompt = additionalPrompt,
            targetTokens = targetTokens,
            isAuto = isAuto,
        )
        // Telemetry must never be able to fail a compaction that already succeeded: the summary is
        // stored at this point, and an estimate over a large conversation can throw on its own.
        runCatching {
            val latest = getConversationFlow(conversation.id).value
            val event = CompactionEvent(
                conversationId = conversation.id.toString(),
                trigger = if (isAuto) CompactionTrigger.AUTO else CompactionTrigger.MANUAL,
                status = CompactionStatus.CREATED,
                tokensBefore = ContextBudgetPlanner.estimateContextTokens(conversation.currentMessages),
                tokensAfter = ContextBudgetPlanner.estimateContextTokens(
                    loadCompactedMessageView(latest).messages,
                ),
                summaryChars = compaction.summary.length,
                modelId = compaction.summaryModelId.toString(),
                atMs = System.currentTimeMillis(),
            )
            CompactionDiagnostics.record(event)
            Log.i(TAG, event.render())
        }.onFailure { error ->
            Log.w(TAG, "compaction telemetry failed: ${error.message}")
        }
        scheduleFactExtraction(compaction)
        return compaction
    }

    /**
     * Extracts facts from a freshly stored summary in the app scope, and forgets about it.
     *
     * Facts are scoped to the assistant that owns the conversation. Global memory stays the
     * assistant-agnostic bank it has always been, because a fact describes the work (a service,
     * a project, a machine) rather than the persona that happened to be selected for the turn.
     */
    private fun scheduleFactExtraction(compaction: ConversationCompaction) {
        val assistantId = runCatching {
            getConversationFlow(compaction.conversationId).value.assistantId.toString()
        }.getOrNull() ?: return
        appScope.launch {
            // A setting, not a constant: this is one extra model call per compaction. Read here
            // rather than at schedule time so a toggle flipped in between still takes effect.
            val enabled = runCatching { settingsStore.settingsFlow.first().enableFactExtraction }
                .getOrDefault(false)
            if (!enabled) return@launch
            // Read-only subagent sessions don't write to the fact base: that's someone else's context, and writing it in would pollute the assistant's long-term memory.
            if (runCatching { me.rerere.rikkalaw.subagent.SubAgentSurface.frozenFor(compaction.conversationId) }
                    .getOrNull() != null
            ) {
                return@launch
            }
            // The assistant turns off the memory by itself: it does not retrieve even if the global switch is on.
            val owner = runCatching {
                val ownerId = getConversationFlow(compaction.conversationId).value.assistantId
                settingsStore.settingsFlow.first().assistants.firstOrNull { it.id == ownerId }
            }.getOrNull()
            if (owner != null && !owner.enableMemory) return@launch
            runCatching {
                factExtractor.extract(
                    assistantId = assistantId,
                    sourceConversationId = compaction.conversationId.toString(),
                    summary = compaction.summary,
                    generate = { prompt ->
                        generateFactExtractionText(prompt, compaction.conversationId)
                    },
                )
            }.onSuccess { written ->
                if (written > 0) Log.i(TAG, "fact extraction stored $written fact(s)")
            }.onFailure { error ->
                Log.w(TAG, "fact extraction failed; the compaction is unaffected", error)
            }
        }
    }

    /**
     * One bounded, accounted model call for extraction, reusing the compression model.
     *
     * The same `resolveCompressionModel` the summariser uses: extraction is the same class of
     * background work, so a user who picked a cheap model for compaction has already said what
     * they want to pay for this.
     */
    private suspend fun generateFactExtractionText(
        prompt: String,
        conversationId: Uuid,
    ): String {
        val settings = settingsStore.settingsFlow.first()
        val model = resolveCompressionModel(settings)
            ?: error("no enabled provider is available for fact extraction")
        val provider = model.findProvider(settings.providers)
            ?: error("provider not found")
        check(provider.enabled) { "provider '${provider.name}' is disabled" }
        val handler = providerManager.getProviderByType(provider)
        return withTimeout(FACT_EXTRACTION_TIMEOUT_MS) {
            withContext(
                UsageCallContext(
                    purpose = UsagePurpose.MEMORY_EXTRACT,
                    conversationId = conversationId.toString(),
                )
            ) {
                handler.generateText(
                    providerSetting = provider,
                    messages = listOf(UIMessage.user(prompt)),
                    params = backgroundTextGenerationParams(model, conversationId)
                        .copy(maxTokens = 800),
                ).message.toText()
            }
        }
    }

    private suspend fun summarizeAndStore(
        conversation: Conversation,
        settings: Settings,
        messagesToCompress: List<UIMessage>,
        rawTailStartIndex: Int,
        additionalPrompt: String,
        targetTokens: Int,
        isAuto: Boolean,
    ): ConversationCompaction = withTimeout(COMPACTION_TOTAL_TIMEOUT_MS) {
        require(messagesToCompress.isNotEmpty()) { "No messages selected for compression" }
        require(rawTailStartIndex in 1..conversation.messageNodes.size) {
            "Invalid compaction boundary"
        }

        val model = resolveCompressionModel(settings)
            ?: throw IllegalStateException(compressionModelUnavailableMessage())
        val provider = model.findProvider(settings.providers)
            ?: throw IllegalStateException("Provider not found")
        // Same defence as handleLlmTurn — refuse to compress against a disabled provider.
        // resolveCompressionModel already skips disabled providers, so this only guards against
        // a provider being disabled between resolution and this point.
        if (!provider.enabled) {
            throw IllegalStateException(
                "Provider '${provider.name}' is disabled — cannot compress. " +
                    "Re-enable it in Settings → Providers, or set a different compression model."
            )
        }

        val providerHandler = providerManager.getProviderByType(provider)
        // In token-threshold mode the user has supplied an explicit request-size ceiling for
        // this model family. Prefer it over missing/stale provider metadata. In percent mode we
        // still use the model's advertised context, falling back to the planner's conservative
        // default when a provider does not publish one.
        val compressionContextLength = compactionContextLength(settings, model)
        val hasExplicitCompressionContext = settings.autoCompactionThresholdMode ==
            AutoCompactionThresholdMode.TOKENS
        val inputBudgetTokens = ContextCompactionPlanner.inputBudgetTokens(
            contextLength = compressionContextLength,
            targetTokens = targetTokens,
            allowFullContext = hasExplicitCompressionContext,
        )
        val mapInputBudgetTokens = ContextCompactionPlanner.mapInputBudgetTokens(
            inputBudgetTokens = inputBudgetTokens,
            allowLargeContext = hasExplicitCompressionContext,
        )
        val rawContextRetentionReport = ContextCompactionPlanner.rawContextRetentionReport(
            conversation.currentMessages.drop(rawTailStartIndex)
        )
        // Reserve roughly one third of the configured target for a deterministic ledger of
        // completed tool results. This remains in the request even if the model's prose summary
        // ignores a tool record.
        val toolDigest = ContextCompactionPlanner.mandatoryToolExecutionDigest(
            messages = messagesToCompress,
            maxTokens = (targetTokens / 3).coerceAtLeast(1),
        )
        // The deterministic tool digest is appended after the model response. It does not
        // consume the model's output budget, so keep the configured prose target intact.
        val modelSummaryTargetTokens = targetTokens.coerceAtLeast(1)

        suspend fun compressSources(
            sources: List<String>,
            requestedTargetTokens: Int,
        ): String {
            val contentToCompress = sources.joinToString("\n\n")
            val prompt = buildString {
                // Put this before the editable prompt and the source material so it remains a
                // top-level instruction even when a user wrote a minimal custom template.
                append(ContextCompactionPlanner.requiredToolRetentionInstructions())
                if (rawContextRetentionReport.isNotBlank()) {
                    appendLine()
                    appendLine()
                    appendLine(
                        "SCOPE NOTE: This request summarizes only a prefix of the conversation. " +
                            "Completed tool calls remain verbatim after the generated summary. " +
                            "Do not claim that the whole conversation has no tool calls."
                    )
                }
                appendLine()
                appendLine()
                append(
                    settings.compressPrompt.applyPlaceholders(
                        "content" to contentToCompress,
                        "target_tokens" to requestedTargetTokens.toString(),
                        "additional_context" to if (additionalPrompt.isNotBlank()) {
                            "Additional instructions from user: $additionalPrompt"
                        } else "",
                        "locale" to Locale.getDefault().displayName
                    )
                )
            }

            val result = withTimeout(COMPACTION_REQUEST_TIMEOUT_MS) {
                withContext(UsageCallContext(purpose = UsagePurpose.COMPACTION, conversationId = conversation.id.toString())) { providerHandler.generateText(
                    providerSetting = provider,
                    messages = listOf(UIMessage.user(prompt)),
                    params = backgroundTextGenerationParams(model, conversation.id).copy(
                        maxTokens = requestedTargetTokens,
                    ),
                ) }
            }

            return result.message.toText().trim()
                .takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Failed to generate compressed summary")
        }

        // Ordinary compression is a map pass over a small number of large groups. The full
        // source is used whenever it fits within a reasonable request count. Providers that omit
        // context metadata can otherwise turn one large tool result into dozens of tiny serial
        // requests, so switch to the bounded per-tool preview only for that pathological plan.
        val fullSources = messagesToCompress.map(ContextCompactionPlanner::sourceText)
        val fullSourceGroups = ContextCompactionPlanner.partitionSources(
            sources = fullSources,
            maxInputTokens = mapInputBudgetTokens,
        )
        var sourceGroups = fullSourceGroups
        var usingMapPreviews = false
        if (fullSourceGroups.size > MAX_FULL_CONTEXT_MAP_GROUPS) {
            val previewSources = messagesToCompress.map(ContextCompactionPlanner::mapSourceText)
            val previewGroups = ContextCompactionPlanner.partitionSources(
                sources = previewSources,
                maxInputTokens = mapInputBudgetTokens,
            )
            if (previewGroups.size < fullSourceGroups.size) {
                sourceGroups = previewGroups
                usingMapPreviews = true
            }
        }
        check(sourceGroups.isNotEmpty()) { "No usable messages selected for compression" }
        Log.i(
            TAG,
            "Compaction plan: model=${model.modelId}, contextLimit=" +
                "${compressionContextLength ?: "default"}, inputBudget=$mapInputBudgetTokens, " +
                "fullGroups=${fullSourceGroups.size}, selectedGroups=${sourceGroups.size}, " +
                "parallelism=$MAX_PARALLEL_COMPACTION_REQUESTS, mapPreviews=$usingMapPreviews",
        )

        suspend fun compressGroups(
            groups: List<List<String>>,
            requestedTargetTokens: Int,
        ): List<String> = groups
            .chunked(MAX_PARALLEL_COMPACTION_REQUESTS)
            .flatMap { batch ->
                coroutineScope {
                    batch.map { group ->
                        async(Dispatchers.IO) {
                            compressSources(group, requestedTargetTokens)
                        }
                    }.awaitAll()
                }
            }

        var reductionPasses = 0
        var finalSummary: String? = null
        while (finalSummary == null) {
            val passTargetTokens = if (sourceGroups.size == 1) {
                modelSummaryTargetTokens.coerceAtMost(COMPACTION_MAX_REQUEST_OUTPUT_TOKENS)
            } else {
                ContextCompactionPlanner.mapOutputTargetTokens(
                    finalTargetTokens = ContextCompactionPlanner.intermediateTargetTokens(
                        finalTargetTokens = modelSummaryTargetTokens,
                        inputBudgetTokens = mapInputBudgetTokens,
                    ),
                    groupCount = sourceGroups.size,
                    maxPerRequestTokens = COMPACTION_MAX_REQUEST_OUTPUT_TOKENS,
                )
            }
            Log.i(
                TAG,
                "Compaction pass ${reductionPasses + 1}: groups=${sourceGroups.size}, " +
                    "targetTokens=$passTargetTokens",
            )
            val summaries = compressGroups(sourceGroups, passTargetTokens)
            val combinedSummary = summaries.joinToString("\n\n")
            if (
                summaries.size == 1 ||
                ContextCompactionPlanner.estimateTokens(combinedSummary) <= mapInputBudgetTokens
            ) {
                // Preserve group order. For the common two-group case this is the final result,
                // so no extra reduce request is needed.
                finalSummary = combinedSummary
                continue
            }

            sourceGroups = ContextCompactionPlanner.partitionSources(
                sources = summaries,
                maxInputTokens = mapInputBudgetTokens,
            )
            reductionPasses++
            check(reductionPasses <= 12) {
                "Compression model did not reduce the conversation enough to merge its summaries"
            }
        }

        val expectedBoundary = conversation.messageNodes
            .take(rawTailStartIndex)
            .map { node -> node.id to node.currentMessage.id }
        val latestBoundary = getConversationFlow(conversation.id).value.messageNodes
            .take(rawTailStartIndex)
            .map { node -> node.id to node.currentMessage.id }
        check(expectedBoundary == latestBoundary) {
            "Conversation changed while context was being compressed"
        }

        val compaction = ConversationCompaction(
            conversationId = conversation.id,
            summary = listOfNotNull(
                finalSummary,
                toolDigest.takeIf { it.isNotBlank() },
                rawContextRetentionReport.takeIf { it.isNotBlank() },
            )
                .joinToString("\n\n"),
            tailStartNodeId = conversation.messageNodes.getOrNull(rawTailStartIndex)?.id,
            sourceEndNodeId = conversation.messageNodes[rawTailStartIndex - 1].id,
            summaryModelId = model.id,
            isAuto = isAuto,
            sourceTokenEstimate = ContextBudgetPlanner.estimateInputTokens(messagesToCompress),
            createdAt = Instant.now(),
        )
        conversationRepo.upsertCompaction(compaction)
        compaction
    }

    // ---- notify ----

    private fun sendGenerationDoneNotification(conversationId: Uuid, senderName: String) {
        // Cancel Live Update notification first
        cancelLiveUpdateNotification(conversationId)

        val conversation = getConversationFlow(conversationId).value
        context.sendNotification(
            channelId = CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
            notificationId = 1
        ) {
            title = senderName
            content = conversation.currentMessages.lastOrNull()?.toText()?.take(50)?.trim() ?: ""
            autoCancel = true
            useDefaults = true
            category = NotificationCompat.CATEGORY_MESSAGE
            contentIntent = getPendingIntent(context, conversationId)
        }
    }

    private fun sendToolApprovalRequiredNotification(
        conversationId: Uuid,
        senderName: String,
        pendingTool: UIMessagePart.Tool,
    ) {
        val toolName = pendingTool.toolName
            .removePrefix("mcp__")
            .substringAfter("__", missingDelimiterValue = pendingTool.toolName.removePrefix("mcp__"))
        context.sendNotification(
            channelId = CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID,
            notificationId = 1,
        ) {
            title = senderName
            content = "${context.getString(R.string.setting_mcp_page_needs_approval)}: $toolName"
            autoCancel = true
            useDefaults = true
            category = NotificationCompat.CATEGORY_MESSAGE
            contentIntent = getPendingIntent(context, conversationId)
        }
    }

    private fun getLiveUpdateNotificationId(conversationId: Uuid): Int {
        // +10000 keeps this space clear of the other fixed notification ids this app uses
        // (generation-done = 1; WebServerService FGS = 2001; MediaPlaybackService FGS = 7001;
        // TelegramBotService FGS = 0xA1B2 = 41394): the sequence would need >31,394 concurrently
        // tracked conversations to reach the nearest of those, which never happens in practice.
        return notificationSequenceFor(conversationId) + 10000
    }

    private fun sendLiveUpdateNotification(
        conversationId: Uuid,
        messages: List<UIMessage>,
        senderName: String
    ) {
        val lastMessage = messages.lastOrNull() ?: return
        val parts = lastMessage.parts

        // Determine current status
        val (chipText, statusText, contentText) = determineNotificationContent(parts)

        context.sendNotification(
            channelId = CHAT_LIVE_UPDATE_NOTIFICATION_CHANNEL_ID,
            notificationId = getLiveUpdateNotificationId(conversationId)
        ) {
            title = senderName
            content = contentText
            subText = statusText
            ongoing = true
            onlyAlertOnce = true
            category = NotificationCompat.CATEGORY_PROGRESS
            useBigTextStyle = true
            contentIntent = getPendingIntent(context, conversationId)
            requestPromotedOngoing = true
            shortCriticalText = chipText
        }
    }

    private fun determineNotificationContent(parts: List<UIMessagePart>): Triple<String, String, String> {
        // Check the most recent part to determine status
        val lastReasoning = parts.filterIsInstance<UIMessagePart.Reasoning>().lastOrNull()
        val lastTool = parts.filterIsInstance<UIMessagePart.Tool>().lastOrNull()
        val lastText = parts.filterIsInstance<UIMessagePart.Text>().lastOrNull()

        return when {
            // Executing tool
            lastTool != null && !lastTool.isExecuted -> {
                // MCP tools are exposed as `mcp__<serverSlug>_<serverName>__<toolName>`; strip
                // both the prefix and the server segment so the notification shows the bare tool
                // name. Non-MCP tool names (no `mcp__` prefix) fall through unchanged via the
                // missingDelimiterValue, instead of being truncated at an embedded `__`.
                val toolName = lastTool.toolName
                    .removePrefix("mcp__")
                    .substringAfter("__", missingDelimiterValue = lastTool.toolName.removePrefix("mcp__"))
                Triple(
                    context.getString(R.string.notification_live_update_chip_tool),
                    context.getString(R.string.notification_live_update_tool, toolName),
                    lastTool.input.take(100)
                )
            }
            // Thinking (Reasoning is not over yet)
            lastReasoning != null && lastReasoning.finishedAt == null -> {
                Triple(
                    context.getString(R.string.notification_live_update_chip_thinking),
                    context.getString(R.string.notification_live_update_thinking),
                    lastReasoning.reasoning.takeLast(200)
                )
            }
            // Writing reply
            lastText != null -> {
                Triple(
                    context.getString(R.string.notification_live_update_chip_writing),
                    context.getString(R.string.notification_live_update_writing),
                    lastText.text.takeLast(200)
                )
            }
            // Default state
            else -> {
                Triple(
                    context.getString(R.string.notification_live_update_chip_writing),
                    context.getString(R.string.notification_live_update_title),
                    ""
                )
            }
        }
    }

    private fun cancelLiveUpdateNotification(conversationId: Uuid) {
        context.cancelNotification(getLiveUpdateNotificationId(conversationId))
    }

    private fun getPendingIntent(context: Context, conversationId: Uuid): PendingIntent {
        val intent = Intent(context, RouteActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("conversationId", conversationId.toString())
        }
        return PendingIntent.getActivity(
            context,
            // +1_000_000 keeps this request-code space clear of NotificationTool.kt's own
            // per-conversation sequence (also small ints starting at 1): both target the same
            // RouteActivity with no action/data/categories set, so those intents are
            // Intent.filterEquals-equal aside from extras, meaning the request code is the only
            // thing that tells two PendingIntents apart. Sharing a small-int range would risk a
            // notification-tool PendingIntent for one conversation overwriting a chat
            // PendingIntent for a different one via FLAG_UPDATE_CURRENT.
            notificationSequenceFor(conversationId) + 1_000_000,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    // ---- Conversation status update ----

    private fun updateConversation(
        conversationId: Uuid,
        conversation: Conversation,
        checkFiles: Boolean = true,
    ) {
        if (conversation.id != conversationId) return
        val session = getOrCreateSession(conversationId)
        // Streaming hot path (once per token) skips attachment scanning: chunk only appends/updates the current message,
        // Attachments will not be removed, and checkFilesDelete needs to traverse the parts of all messages to calculate the difference.
        // When the user edits, deletes, or favorites, go to updateConversationState, and the scans there are retained as they are.
        if (checkFiles) checkFilesDelete(conversation, session.state.value)
        session.state.value = conversation
    }

    fun updateConversationState(conversationId: Uuid, update: (Conversation) -> Conversation) {
        // Atomic compare-and-set via StateFlow.update so two concurrent writers can't
        // race on read-modify-write (each reading the SAME pre-state and overwriting
        // each other). Also routes through checkFilesDelete so attached files keep
        // being garbage-collected when removed from the conversation.
        val session = getOrCreateSession(conversationId)
        session.state.update { current ->
            val next = update(current)
            if (next.id != conversationId) current
            else {
                checkFilesDelete(next, current)
                next
            }
        }
    }

    /**
     * Move the session to a folder (folderId is null to move out to Uncategorized).
     *
     * If the session currently has an active session (being viewed or generated in the background), synchronize the memory state first and then log it into the database:
     * Otherwise, only the database folder_id is changed, and the Conversation in the memory is still the old folderId.
     * Any subsequent saveConversation(id, state.value) will use the entire object to overwrite folder_id back to the old value, causing the movement to be lost.
     * Modify the memory first to ensure that the entire object in this window is saved with the new folderId.
     */
    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        if (sessions.containsKey(conversationId)) {
            updateConversationState(conversationId) { it.copy(folderId = folderId) }
        }
        conversationRepo.updateConversationFolderId(conversationId, folderId)
    }

    /**
     * Move sessions to folders in batches (folderId is null to move out to uncategorized).
     * Same as [moveConversationToFolder]: synchronize the active session memory state first, and then delete the database in batches.
     * Avoid subsequent overwriting of folder_id back to the old value when saving the entire object.
     */
    suspend fun moveConversationsToFolder(conversationIds: Collection<Uuid>, folderId: Uuid?) {
        val ids = conversationIds.distinct()
        if (ids.isEmpty()) return
        ids.forEach { conversationId ->
            if (sessions.containsKey(conversationId)) {
                updateConversationState(conversationId) { it.copy(folderId = folderId) }
            }
        }
        conversationRepo.updateConversationsFolderId(ids, folderId)
    }

    /**
     * Move conversations to another assistant in batches.
     *
     * Folders are divided by assistants. After changing assistants, the old folders will not be visible under the new assistants, so the folderId will be cleared as well.
     * (Same as single move). The active session synchronizes the memory state first to avoid saving the entire object and writing back the assistantId.
     * Also clear the tool authorization "Allowed by this dialog": the tools available to the new assistant may be completely different.
     */
    suspend fun moveConversationsToAssistant(conversationIds: Collection<Uuid>, targetAssistantId: Uuid) {
        val ids = conversationIds.distinct()
        if (ids.isEmpty()) return
        ids.forEach { conversationId ->
            if (sessions.containsKey(conversationId)) {
                updateConversationState(conversationId) {
                    it.copy(assistantId = targetAssistantId, folderId = null)
                }
            }
        }
        ids.forEach { conversationId ->
            val full = conversationRepo.getConversationById(conversationId) ?: return@forEach
            me.rerere.rikkalaw.data.ai.tools.ToolApprovalAllowList.clearChat(conversationId)
            conversationRepo.updateConversation(
                full.copy(assistantId = targetAssistantId, folderId = null)
            )
        }
    }

    /**
     * Tombstone for deleted session. Valid within the process: Prevents generation closing and life cycle flushing from inserting back newly deleted sessions.
     * After the process is restarted, the session is originally empty and does not need to be persisted.
     */
    private val deletedConversationIds = ConcurrentHashMap.newKeySet<Uuid>()

    /**
     * Delete conversations in batches. First mark the tombstone and stop the generation, then discard the memory session, and finally delete the database in the persistence lock.
     * Prevent an ongoing save from writing lines back. File and search index go to [ConversationRepository.deleteConversation].
     */
    suspend fun deleteConversations(conversationIds: Collection<Uuid>) {
        val ids = conversationIds.distinct()
        if (ids.isEmpty()) return
        deletedConversationIds.addAll(ids)
        ids.forEach { id ->
            if (sessions[id]?.isGenerating == true) {
                runCatching { stopGeneration(id) }
                    .onFailure { Log.w(TAG, "stop before batch delete failed for $id", it) }
            }
            dropSession(id)
        }
        ids.forEach { id ->
            persistenceMutexFor(id).withLock {
                val conversation = conversationRepo.getConversationById(id) ?: return@withLock
                conversationRepo.deleteConversation(conversation)
            }
        }
    }

    /**
     * Rename session. If the session currently has an active session, synchronize the memory state first and then log it into the database:
     * Otherwise, only the database title is changed, and the Conversation in the memory is still the old title.
     * Any subsequent saveConversation(id, state.value) will use the entire object to overwrite the title back to the old value, causing the rename to be lost.
     */
    suspend fun renameConversation(conversationId: Uuid, title: String) {
        if (sessions.containsKey(conversationId)) {
            updateConversationState(conversationId) { it.copy(title = title) }
        }
        conversationRepo.renameConversation(conversationId, title)
    }

    /**
     * Whether there is a conversation in the folder that is generating replies.
     * Only active sessions may be generated; the memory state folderId is authoritative (movement will synchronize the memory state first).
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean {
        return sessions.values.any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     
     *
     * First empty the active session folderId belonging to the folder in the memory, and then delete the library:
     * Otherwise, clearFolder only changes the database, and the active session memory state still points to the folder.
     * Subsequent saves of the entire object will write back a deleted folder_id, causing the session to be left dangling in the list.
     */
    suspend fun deleteFolder(folderId: Uuid) {
        sessions.values
            .filter { it.state.value.folderId == folderId }
            .forEach { updateConversationState(it.id) { c -> c.copy(folderId = null) } }
        folderRepository.deleteFolder(folderId)
    }

    private fun checkFilesDelete(newConversation: Conversation, oldConversation: Conversation) {
        val session = sessions[newConversation.id]
        val queuedFiles = (session?.messageQueue?.state?.value?.messages.orEmpty() +
                listOfNotNull(session?.submittingMessage))
            .flatMap { it.parts }.localFileUrls().map { it.toUri() }
        val newFiles = newConversation.files + queuedFiles
        val oldFiles = oldConversation.files
        val deletedFiles = oldFiles.filter { file ->
            newFiles.none { it == file }
        }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.w(TAG, "checkFilesDelete: $deletedFiles")
        }
    }

    private fun markStreamingPersistence(conversationId: Uuid) {
        pendingStreamingPersistence[conversationId] = streamingPersistenceSequence.incrementAndGet()
    }

    /** Persist a stream snapshot at most twice per second while keeping the collector ordered. */
    private suspend fun persistStreamingStateIfDue(conversationId: Uuid) {
        val now = SystemClock.elapsedRealtime()
        val last = lastStreamingPersistAt[conversationId]
        if (last == null || now - last >= STREAMING_PERSIST_INTERVAL_MS) {
            persistStreamingStateNow(conversationId)
        }
    }

    /**
     * Persist the newest in-memory state. The snapshot is read while the persistence mutex is
     * held, so a user edit/approval racing with a stream flush cannot be overwritten by an older
     * chunk. A failed write leaves the dirty marker in place for the next chunk or lifecycle flush.
     */
    private suspend fun persistStreamingStateNow(
        conversationId: Uuid,
        updateSearchIndex: Boolean = false,
    ) {
        val observedMarker = pendingStreamingPersistence[conversationId] ?: return
        val persisted = runCatching {
            persistenceMutexFor(conversationId).withLock {
                persistConversationSnapshot(
                    conversationId = conversationId,
                    conversation = getConversationFlow(conversationId).value,
                    updateSearchIndex = updateSearchIndex,
                )
            }
        }.onFailure {
            Log.w(TAG, "persistStreamingStateNow failed for $conversationId", it)
        }.getOrDefault(false)

        if (persisted) {
            lastStreamingPersistAt[conversationId] = SystemClock.elapsedRealtime()
            // Keep a marker that arrived while the transaction was running.
            pendingStreamingPersistence.remove(conversationId, observedMarker)
        }
    }

    private suspend fun flushStreamingPersistence() {
        val ids = buildSet {
            addAll(pendingStreamingPersistence.keys)
            sessions.values
                .filter { it.isGenerating }
                .mapTo(this) { it.id }
        }
        ids.forEach { persistStreamingStateNow(it) }
    }

    suspend fun saveConversation(conversationId: Uuid, conversation: Conversation) {
        persistenceMutexFor(conversationId).withLock {
            val updatedConversation = conversation.copy()
            if (!persistConversationSnapshot(conversationId, updatedConversation)) return@withLock
            updateConversation(conversationId, updatedConversation)
        }
    }

    /** Room write shared by explicit saves and stream snapshots. Caller holds the persistence mutex. */
    private suspend fun persistConversationSnapshot(
        conversationId: Uuid,
        conversation: Conversation,
        updateSearchIndex: Boolean = true,
    ): Boolean {
        if (conversation.id in deletedConversationIds) return false
        val exists = conversationRepo.existsConversationById(conversation.id)
        if (!exists && conversation.title.isBlank() && conversation.messageNodes.isEmpty()) {
            return false // New session and not saved if empty
        }
        // Refuse to overwrite a non-empty stored row with an empty in-memory snapshot.
        // This is the silent-data-loss guard: handleToolApproval / stopGeneration / etc.
        // could be called against an unhydrated session (post-restart), build an empty
        // updatedConversation, and call saveConversation. Without this guard we'd wipe
        // the Pending tool the user was trying to approve.
        if (exists && conversation.messageNodes.isEmpty()) {
            val storedHasContent = runCatching {
                conversationRepo.getConversationById(conversation.id)?.messageNodes?.isNotEmpty() == true
            }.getOrDefault(false)
            if (storedHasContent) {
                Log.w(TAG, "saveConversation: refusing to overwrite non-empty $conversationId with empty snapshot — likely an unhydrated session")
                return false
            }
        }

        if (!exists) {
            conversationRepo.insertConversation(
                conversation = conversation,
                updateSearchIndex = updateSearchIndex,
            )
        } else {
            conversationRepo.updateConversation(
                conversation = conversation,
                updateSearchIndex = updateSearchIndex,
            )
        }

        // Deleting the message or switching branches may also unblock tool approval, and recheck the queue after successful saving.
        // The scheduler still checks for current build tasks, pending tools, pause status, and editing placeholders.
        dispatchNextQueuedMessage(conversationId)
        return true
    }

    // ---- Translate message ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) {
        appScope.launch(Dispatchers.IO) {
            try {
                val settings = settingsStore.settingsFlow.first()

                val messageText = message.parts.filterIsInstance<UIMessagePart.Text>()
                    .joinToString("\n\n") { it.text }
                    .trim()

                if (messageText.isBlank()) return@launch

                // Set loading state for translation
                val loadingText = context.getString(R.string.translating)
                updateTranslationField(conversationId, message.id, loadingText)

                translationHandler.translateText(
                    settings = settings,
                    sourceText = messageText,
                    targetLanguage = targetLanguage
                ) { translatedText ->
                    // Update translation field in real-time
                    updateTranslationField(conversationId, message.id, translatedText)
                }.collect { /* Final translation already handled in onStreamUpdate */ }

                // Save the conversation after translation is complete
                saveConversation(conversationId, getConversationFlow(conversationId).value)
            } catch (e: Exception) {
                // Clear translation field on error
                clearTranslationField(conversationId, message.id)
                addError(e, conversationId, title = context.getString(R.string.error_title_translate_message))
            }
        }
    }

    private fun updateTranslationField(
        conversationId: Uuid,
        messageId: Uuid,
        translationText: String
    ) {
        val currentConversation = getConversationFlow(conversationId).value
        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.messages.any { it.id == messageId }) {
                val updatedMessages = node.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(translation = translationText)
                    } else {
                        msg
                    }
                }
                node.copy(messages = updatedMessages)
            } else {
                node
            }
        }

        updateConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    // ---- Message operation ----

    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>
    ) {
        if (parts.isEmptyInputMessage()) return

        val currentConversation = getConversationFlow(conversationId).value
        val settings = settingsStore.settingsFlow.first()
        val assistant = AssistantResolver.forConversation(
            assistants = settings.assistants,
            conversationAssistantId = currentConversation.assistantId,
            currentAssistantId = settings.assistantId,
        ).assistant
        val processedParts = preprocessUserInputParts(parts, assistant)
        var edited = false

        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (!node.messages.any { it.id == messageId }) {
                return@map node
            }
            edited = true

            node.copy(
                messages = node.messages + UIMessage(
                    role = node.role,
                    parts = processedParts,
                ),
                selectIndex = node.messages.size
            )
        }

        if (!edited) return

        clearCompactionIfPrefixChanged(
            conversationId,
            before = currentConversation.messageNodes,
            after = updatedNodes,
            reason = "edit message",
        )
        saveConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid
    ): Conversation {
        val currentConversation = getConversationFlow(conversationId).value
        val targetNodeIndex = currentConversation.messageNodes.indexOfFirst { node ->
            node.messages.any { it.id == messageId }
        }
        if (targetNodeIndex == -1) {
            throw NotFoundException("Message not found")
        }

        val copiedNodes = currentConversation.messageNodes
            .subList(0, targetNodeIndex + 1)
            .map { node ->
                node.copy(
                    id = Uuid.random(),
                    messages = node.messages.map { message ->
                        message.copy(
                            parts = message.parts.map { part ->
                                part.copyWithForkedFileUrl()
                            }
                        )
                    }
                )
            }

        val forkConversation = createForkConversation(currentConversation, copiedNodes)

        saveConversation(forkConversation.id, forkConversation)
        return forkConversation
    }

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) {
        val currentConversation = getConversationFlow(conversationId).value
        val targetNode = currentConversation.messageNodes.firstOrNull { it.id == nodeId }
            ?: throw NotFoundException("Message node not found")

        if (selectIndex !in targetNode.messages.indices) {
            throw BadRequestException("Invalid selectIndex")
        }

        if (targetNode.selectIndex == selectIndex) {
            return
        }

        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.id == nodeId) {
                node.copy(selectIndex = selectIndex)
            } else {
                node
            }
        }

        clearCompactionIfPrefixChanged(
            conversationId,
            before = currentConversation.messageNodes,
            after = updatedNodes,
            reason = "select branch",
        )
        saveConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        val currentConversation = getConversationFlow(conversationId).value
        val updatedConversation = buildConversationAfterMessageDelete(currentConversation, messageId)

        if (updatedConversation == null) {
            if (failIfMissing) {
                throw NotFoundException("Message not found")
            }
            return
        }

        clearCompactionIfPrefixChanged(
            conversationId,
            before = currentConversation.messageNodes,
            after = updatedConversation.messageNodes,
            reason = "delete message",
        )
        saveConversation(conversationId, updatedConversation)
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    private fun buildConversationAfterMessageDelete(
        conversation: Conversation,
        messageId: Uuid,
    ): Conversation? {
        val targetNodeIndex = conversation.messageNodes.indexOfFirst { node ->
            node.messages.any { it.id == messageId }
        }
        if (targetNodeIndex == -1) {
            return null
        }

        val updatedNodes = conversation.messageNodes.mapIndexedNotNull { index, node ->
            if (index != targetNodeIndex) {
                return@mapIndexedNotNull node
            }

            val nextMessages = node.messages.filterNot { it.id == messageId }
            if (nextMessages.isEmpty()) {
                return@mapIndexedNotNull null
            }

            val nextSelectIndex = node.selectIndex.coerceAtMost(nextMessages.lastIndex)
            node.copy(
                messages = nextMessages,
                selectIndex = nextSelectIndex,
            )
        }

        return conversation.copy(messageNodes = updatedNodes)
    }

    private fun UIMessagePart.copyWithForkedFileUrl(): UIMessagePart {
        fun copyLocalFileIfNeeded(url: String): String {
            if (!url.startsWith("file:")) return url
            val copied = filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()
            return copied?.toString() ?: url
        }

        return when (this) {
            is UIMessagePart.Image -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Document -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Video -> copy(url = copyLocalFileIfNeeded(url))
            is UIMessagePart.Audio -> copy(url = copyLocalFileIfNeeded(url))
            else -> this
        }
    }

    fun clearTranslationField(conversationId: Uuid, messageId: Uuid) {
        val currentConversation = getConversationFlow(conversationId).value
        val updatedNodes = currentConversation.messageNodes.map { node ->
            if (node.messages.any { it.id == messageId }) {
                val updatedMessages = node.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(translation = null)
                    } else {
                        msg
                    }
                }
                node.copy(messages = updatedMessages)
            } else {
                node
            }
        }

        updateConversation(conversationId, currentConversation.copy(messageNodes = updatedNodes))
    }

    // Stop the current session generation task (without clearing the session cache)
    suspend fun stopGeneration(conversationId: Uuid) {
        // The user actively stops: unconsumed interjections are discarded to avoid popping up suddenly in the next round.
        ConversationSteers.clear(conversationId)

        // The user's stop is for the whole turn, children included: a sub-agent's generation runs
        // on its own scope, so cancelling this conversation's jobs alone left every dispatched run
        // alive — still calling tools, still billing. Telegram's /stop already did this; the
        // in-app button did not.
        runCatching { subAgentRegistry.cancelAllForParent(conversationId.toString()) }
            .onFailure { Log.w(TAG, "stopGeneration: cancelling sub-agents failed", it) }
        // Cancel BEFORE the mutex so the cancelled coroutines can drain their own writes
        // (which may try to acquire the same mutex via their save path). Also pause the
        // message queue so nothing auto-dispatches into the conversation we're stopping.
        val session = getOrCreateSession(conversationId)
        val jobs = synchronized(session) {
            session.messageQueue.pause()
            session.cancelJobs()
        }
        jobs.forEach { it.join() }

        val convMutex = mutexFor(conversationId)
        convMutex.withLock {
            // Hydrate from disk so we mark Pending tools cancelled even when the user
            // hits /stop after a process restart (sessions map is empty post-restart;
            // the old code returned early on the !sessions[id]?.getJob() check, leaving
            // the persisted Pending tool stranded forever).
            ensureHydrated(conversationId)

            val currentConversation = getConversationFlow(conversationId).value
            // Walk EVERY node, not just the last — Pending tools can appear on a non-last
            // node after branching / regenerate. finishPendingTools is now scoped to
            // tools that are NOT already in a terminal state, so a hardline-blocked
            // Denied tool keeps its original reason rather than being relabeled as
            // "cancelled by user".
            var changed = false
            val updatedNodes = currentConversation.messageNodes.map { node ->
                node.copy(
                    messages = node.messages.map { msg ->
                        val updated = msg.finishPendingTools(::cancelToolByUser)
                        if (updated !== msg) changed = true
                        updated
                    }
                )
            }
            if (!changed) return@withLock

            val updatedConversation = currentConversation.copy(messageNodes = updatedNodes)
            saveConversation(conversationId, updatedConversation)
        }
    }
}
