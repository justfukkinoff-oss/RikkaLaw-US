package me.rerere.rikkalaw.data.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.CustomBody
import me.rerere.ai.provider.CustomHeader
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.core.ReasoningLevel
import me.rerere.rikkalaw.data.ai.tools.LenientLocalToolListSerializer
import me.rerere.rikkalaw.data.ai.tools.LocalToolOption
import me.rerere.rikkalaw.utils.SimpleCache
import java.util.concurrent.TimeUnit
import kotlin.uuid.Uuid

@Serializable
data class Assistant(
    val id: Uuid = Uuid.random(),
    val chatModelId: Uuid? = null, // If null, use the global default model
    val name: String = "",
    val avatar: Avatar = Avatar.Dummy,
    val useAssistantAvatar: Boolean = false, // Use an assistant avatar instead of a model avatar
    val tags: List<Uuid> = emptyList(),
    val systemPrompt: String = "",
    val temperature: Float? = null,
    val topP: Float? = null,
    // The upper limit of the number of contextual messages, which will be truncated in a stepped manner after exceeding the limit; 0 means no limit
    val contextMessageLimit: Int = 0,
    val streamOutput: Boolean = true,
    val enableMemory: Boolean = true,
    val useGlobalMemory: Boolean = false, // Use global shared memory instead of assistants to isolate memory
    val enableRecentChatsReference: Boolean = true,
    val messageTemplate: String = "{{ message }}",
    val presetMessages: List<UIMessage> = emptyList(),
    val quickMessageIds: Set<Uuid> = emptySet(),
    val regexes: List<AssistantRegex> = emptyList(),
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val maxTokens: Int? = null,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBodies: List<CustomBody> = emptyList(),
    val mcpServers: Set<Uuid> = emptySet(),
    // RikkaLaw - redefined: this used to be the set of local-tool GROUPS this assistant had enabled.
    // It is now the set of GATED groups the user turned on. Every other group is unconditional
    // (see LocalToolGates), because a tool catalogue that feeds an embedding model does not get
    // smaller in any way the model notices - the ranking, not the size, decides what a turn sees.
    // The union happens once, in ToolSurfaceResolver.resolve; this field is only ever read through
    // LocalToolGates.effective() for surface purposes. A payload from before the redefinition
    // still decodes: its non-gated entries are simply no longer meaningful, and its gated entries
    // (none, in practice) would be honoured.
    @Serializable(with = LenientLocalToolListSerializer::class)
    val localTools: List<LocalToolOption> = listOf(LocalToolOption.TimeInfo),
    val enableWebSearch: Boolean = false, // Network search switch (independent for each assistant)
    val workspaceId: Uuid? = null,
    /**
     * Allow this assistant to use **all** workspaces: the workspace_* tool will have an optional `workspace` parameter,
     
     *
     * The relationship with [workspaceId] is "main workspace + full access", not one or the other: cold memory, file library and other needs
     * A function to determine the directory still relies on [workspaceId]. When [workspaceId] is empty and here is true,
     * The main workspace takes the most recently accessed ready workspace.
     *
     * Use EncodeDefault.NEVER: unchecked helper payloads remain unchanged byte by byte.
     */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val workspaceAll: Boolean = false,
    val background: String? = null, // Chat page background image address (local file URI or network URL), if null, there will be no background
    val backgroundOpacity: Float = 1.0f, // Background image opacity (0~1)
    val useGradientBackground: Boolean = false, // After opening, the chat page uses dynamic gradient background
    // Per-theme wallpapers. Null falls back to [background], so an assistant that
    // never touched these is byte-identical in the store.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val darkBackground: String? = null, // Dark theme wallpaper, fall back to background when null
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val lightBackground: String? = null, // Light theme wallpaper, returns to background when null
    // Which slot wins. AUTO is the original rule (per-theme slot, else [background]).
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val backgroundMode: AssistantBackgroundMode = AssistantBackgroundMode.AUTO,
    val modeInjectionIds: Set<Uuid> = emptySet(),      // Associated schema injection ID
    val lorebookIds: Set<Uuid> = emptySet(),            // Associated Lorebook ID
    val enabledSkills: Set<String> = emptySet(),        // List of enabled skill names
    val enableTimeReminder: Boolean = false,            // Time interval reminder injection
    val timeReminderIntervalMinutes: Int = 60,          // Time reminder interval (minutes, at least 1 minute)
    // Phase 11 — Sub-agents settings. Defaults to "inherit from main" (null model id +
    // empty system prompt → built-in focused-sub-agent prompt). Each assistant has its
    // own concurrency cap; we hard-cap globally at 16 across all assistants in the engine.
    val subAgentModelId: Uuid? = null,
    val subAgentSystemPrompt: String = "",
    val maxConcurrentSubAgents: Int = 3,
    // Phase 15 — Per-task token budget. Both null = no budget enforcement. The LLM
    // checks via `check_token_usage`; auto-stop integration into GenerationHandler is
    // Phase 15.5 follow-up.
    val tokenBudgetSoftCap: Int? = null,
    val tokenBudgetHardCap: Int? = null,
    // Phase 16 — Fast-path router. Off by default per spec. When ON, ChatService runs
    // FastPathRouter.route() on the user's message before firing the LLM; matched intents
    // execute the matching tool directly and skip the LLM. Conservative matching — falls
    // through to the LLM whenever in doubt. Per-tool HARDLINE / approval still apply at
    // the dispatch level; v1 only matches read-only tools so approval is a non-issue.
    val fastPathRouterEnabled: Boolean = false,
    val allowConversationSystemPrompt: Boolean = false, // Allow dialogs to be overridden individually system prompt
    val allowConversationPromptInjection: Boolean = false, // Allow dialogue to be individually bound to prompt word injection
    // Phase 17 (⑥) — per-tool-result token budget. `null` means "size it from the model
    // window" (one twentieth of the window, clamped to 400..2000 tokens — see
    // ToolResultBudget), which is now the default behaviour rather than an opt-in: the gate
    // no longer waits for a workspace shell to exist, because a conversation without a shell
    // is the one that cannot recover a lost result. A value of 0 or less restores the legacy
    // 32 KB character gate (head-only preview, shell required). Over-budget results are cut
    // by shape (ContentRouter) and the full text is spilled to /tool_outputs/ where
    // `tool_output_read` can page it back.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    val toolResultMaxTokens: Int? = null,
    // Phase 17 (②) — Model-initiated context compaction. Off by default. When ON, this
    // assistant gets a `compact_context` tool that runs the SAME summariser as the manual
    // "compress context" action (ChatService.compressConversation → ContextCompactionPlanner),
    // so the compaction logic itself lives in exactly one place. The shortened context applies
    // from the next turn; the turn that triggered it keeps its raw history.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    val enableCompactContextTool: Boolean = true,
    // Phase 17 (①) — tool exposure. This field used to hold DIRECT / PROGRESSIVE_CATALOG and let an
    // assistant inject every enabled tool's schema up front. RikkaLaw removed the direct dump: the tool
    // list is always built from `tool_search` / `tool_open` plus what the turn actually retrieved,
    // because the embedding model is a prerequisite here rather than an enhancement. The field is
    // gone rather than fixed to one value, so there is no stored mode left to disagree with the
    // behaviour; an old payload's `toolSurfaceMode` is simply an unknown key now
    // (`ignoreUnknownKeys = true`).
    // T-04 / (4) - let `subagent_dispatch` carry a slice of THIS conversation to the
    // sub-agent. Off by default, and the flag gates the tool SCHEMA as well as the
    // behaviour: with it off, the subagent_dispatch definition is byte-identical to the
    // pre-T-04 one (prompt-cache safe), and the model has no parameter to fill in.
    val enableSubAgentContextRefs: Boolean = true,
    // T-09 / (8) — freeze the tool surface of sub-agents this assistant dispatches. Off by
    // default. When ON, every sub-agent conversation is filtered down to the headless-safe
    // surface (no `subagent_*` handles, no per-call-approval tools such as eval_javascript /
    // mcp_add / keystore_*, no device-UI-bound tools), and `subagent_dispatch`'s `tools`
    // parameter finally does something: it narrows that surface further. This matters because a
    // headless run auto-approves every tool it is handed, so an unfrozen child could run a tool
    // that is documented to require a per-call user confirmation.
    // With the flag off no freeze record is ever written and ChatService hands every
    // conversation the exact same List<Tool> it built before T-09 (identity filter).
    // Appended last on purpose: a new field may never shift the position of an existing one.
    val enableSubAgentToolSurface: Boolean = false,
    // T-05 / (3) - retry a transient failure of an idempotent READ-ONLY tool at the execution
    // layer (socket timeout, IO error, retryable HTTP status, or a `{"error":"timeout"}`
    // result envelope) with a short exponential backoff, instead of handing the failure back
    // to the model for a whole extra round-trip. Only tools whose every call is a pure read
    // are eligible, so a retry can never duplicate a side effect. Off by default: while it is
    // off the tool-execution path is byte-identical to before - one attempt, no delay.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    val enableToolExecutionRetry: Boolean = false,
    // T-06 / (7) - cold memory: a Markdown knowledge base on disk that the model searches and
    // reads on demand (memory_index / memory_read / memory_write), instead of the always-injected
    // short records kept by `memory_tool`. Off by default; the two tools are only registered when
    // this is on AND workspaceId is bound AND coldMemoryDir is a usable directory inside it.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    val coldMemoryEnabled: Boolean = false,
    // T-06 / (7) - the cold-memory directory INSIDE the bound workspace, in the same form the
    // working-directory picker writes: "/workspace/notes/memory". Null means "not configured",
    // which registers no tools at all.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    val coldMemoryDir: String? = null,
    // P2-02 - per-tool opt-out. `localTools` toggles a whole LocalToolOption group; this set
    // removes individual tools (matched on their exact `Tool.name`) from an otherwise-enabled
    // group, at the single assembly point (`LocalTools.getTools`). Empty (the default) is a
    // strict no-op: the assembled surface AND the persisted JSON stay exactly as they were,
    // which is why the field is `@EncodeDefault(NEVER)` under the store's `encodeDefaults`.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val disabledLocalTools: Set<String> = emptySet(),
    // P2-07 — per-orchestration token budget for THIS assistant's dispatch trees.
    // One "orchestration" is a parent turn plus every sub-agent run it fans out; the ledger
    // sums all of them by `usage_records.parent_run_id` and P2-13 refuses a further dispatch
    // once the total reaches this ceiling. Null (the default) = unlimited (D8); an expert
    // overrides it for its own run via `AgentDefinition.tokenBudget`. @EncodeDefault(NEVER)
    // keeps an assistant that never touched this setting byte-identical in the store.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val orchestrationTokenBudget: Long? = null,
    // Context budget reminder threshold: percentage of **effective model window** (see Settings.getEffectiveContextLength for analysis).
     // When the compact_context tool is enabled in this assistant, <context_reminder> will be injected into the request when the context estimate reaches this ratio.
    // Let the model decide whether to compress before automatically compressing it. Default 70% - intentionally lower than the default 80% for automatic compression, otherwise the same
    // Under the threshold, the client will preemptively force compression, and the reminder is meaningless (@EncodeDefault(NEVER)) Let the assistant who has not touched this setting
    // Keep the bytes in the store unchanged).
    // Appended last on purpose: a new field may never shift the position of an existing one.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val contextBudgetReminderPercent: Int = 70,
    // P3-03 — tools the user wants attached on every turn of progressive tool mode, whatever the
    // retrieval thinks of the current request. Empty (the default) is a strict no-op, and
    // @EncodeDefault(NEVER) keeps an assistant that never pinned anything byte-identical in the
    // store. Pins survive the retrieval being unavailable: they are the user's word, not a guess.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val pinnedToolNames: List<String> = emptyList(),
    // RikkaLaw P4 — the file library. Off until asked for, like cold memory: indexing a directory
    // costs a model call per chunk, and a feature that spends that without being asked is one
    // users turn off. @EncodeDefault(NEVER) keeps an assistant that never used it byte-identical
    // in the store, which is also why both fields can be appended here safely.
    // Appended last on purpose: a new field may never shift the position of an existing one.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val libraryEnabled: Boolean = false,
    // Blank means the conventional `library/` directory, so turning the switch on does something
    // useful instead of nothing. `/workspace` itself is allowed: the round budget is what makes
    // pointing it at a whole workspace survivable.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val libraryDir: String = "",
)

@Serializable
data class QuickMessage(
    val id: Uuid = Uuid.random(),
    val title: String = "",
    val content: String = "",
)

/**
 * One hot-memory record as the UI sees it.
 *
 * [kind] and [validTo] ride along so the memory page can explain itself: a record that stopped
 * being sent to the model is still listed, and without these two fields the row would look
 * identical to a live one. Both default, so an old serialized payload still decodes.
 */
@Serializable
data class AssistantMemory(
    val id: Int,
    val content: String = "",
    /** Wire value of MemoryKind ("preference" / "fact" / "plan" / "state" / "note"). */
    val kind: String = "note",
    /** Epoch millis; 0 means the record predates the column. */
    val createdAt: Long = 0L,
    /** Non-null = superseded: still shown here, no longer injected into the prompt. */
    val validTo: Long? = null,
)

/**
 * How the chat wallpaper is picked from [Assistant.background] and the per-theme
 * [Assistant.darkBackground] / [Assistant.lightBackground].
 */
@Serializable
enum class AssistantBackgroundMode {
    /** Per-theme wallpaper when set, else the common one (the original behaviour). */
    AUTO,

    /** Always the common wallpaper; the per-theme slots are kept but ignored. */
    GENERAL,
}

@Serializable
enum class AssistantAffectScope {
    USER,
    ASSISTANT,
}

@Serializable
data class AssistantRegex(
    val id: Uuid,
    val name: String = "",
    val enabled: Boolean = true,
    val findRegex: String = "", // regular expression
    val replaceString: String = "", // replace string
    val affectingScope: Set<AssistantAffectScope> = setOf(),
    val visualOnly: Boolean = false, // Whether it affects only visually
)

// During streaming output, each chunk will call replaceRegexes, and the regular compilation results must be cached.
// Otherwise, compilation will be repeated tens of thousands of times during the long reply period; compilation failures will also be cached to avoid repeatedly constructing exceptions.
private val regexCache = SimpleCache.builder<String, Result<Regex>>()
    .expireAfterWrite(10, TimeUnit.MINUTES)
    .build()

private fun compileRegexCached(pattern: String): Regex? {
    regexCache.getIfPresent(pattern)?.let { return it.getOrNull() }
    val result = runCatching { Regex(pattern) }.onFailure { it.printStackTrace() }
    regexCache.put(pattern, result)
    return result.getOrNull()
}

fun String.replaceRegexes(
    assistant: Assistant?,
    scope: AssistantAffectScope,
    visual: Boolean = false
): String {
    if (assistant == null) return this
    if (assistant.regexes.isEmpty()) return this
    return assistant.regexes.fold(this) { acc, regex ->
        if (regex.enabled && regex.visualOnly == visual && regex.affectingScope.contains(scope)) {
            val compiled = compileRegexCached(regex.findRegex) ?: return@fold acc
            try {
                acc.replace(
                    regex = compiled,
                    replacement = regex.replaceString,
                )
            } catch (e: Exception) {
                e.printStackTrace()
                // The replacement string may refer to a non-existent group, and the original string will be returned if it fails.
                acc
            }
        } else {
            acc
        }
    }
}

/**
 *Injection location
 */
@Serializable
enum class InjectionPosition {
    @SerialName("before_system_prompt")
    BEFORE_SYSTEM_PROMPT,   // Before the system prompt word

    @SerialName("after_system_prompt")
    AFTER_SYSTEM_PROMPT,    // After the system prompt word (most commonly used)

    @SerialName("top_of_chat")
    TOP_OF_CHAT,            // The beginning of the conversation (before the first user message)

    @SerialName("bottom_of_chat")
    BOTTOM_OF_CHAT,         // before latest message (before current user input)

    @SerialName("at_depth")
    AT_DEPTH,               // Insert at the specified depth (counting from the latest message forward)
}

/**
 * Prompt word injection
 *
 * - ModeInjection: Injection based on mode switch (such as learning mode)
 * - RegexInjection: Injection based on regular matching (Lorebook)
 */
@Serializable
sealed class PromptInjection {
    abstract val id: Uuid
    abstract val name: String
    abstract val enabled: Boolean
    abstract val priority: Int
    abstract val position: InjectionPosition
    abstract val content: String
    abstract val injectDepth: Int  // Used when position is AT_DEPTH, indicating the position counting forward from the latest message
    abstract val role: MessageRole  // Inject role: USER or ASSISTANT

    /**
     * Pattern injection - triggered based on switch state
     */
    @Serializable
    @SerialName("mode")
    data class ModeInjection(
        override val id: Uuid = Uuid.random(),
        override val name: String = "",
        override val enabled: Boolean = true,
        override val priority: Int = 0,
        override val position: InjectionPosition = InjectionPosition.AFTER_SYSTEM_PROMPT,
        override val content: String = "",
        override val injectDepth: Int = 4,
        override val role: MessageRole = MessageRole.USER,
    ) : PromptInjection()

    /**
     * Regular injection - triggered based on content matching (World Book)
     */
    @Serializable
    @SerialName("regex")
    data class RegexInjection(
        override val id: Uuid = Uuid.random(),
        override val name: String = "",
        override val enabled: Boolean = true,
        override val priority: Int = 0,
        override val position: InjectionPosition = InjectionPosition.AFTER_SYSTEM_PROMPT,
        override val content: String = "",
        override val injectDepth: Int = 4,
        override val role: MessageRole = MessageRole.USER,
        val keywords: List<String> = emptyList(),  // Trigger keywords
        val useRegex: Boolean = false,             // Whether to use regular matching
        val caseSensitive: Boolean = false,        // Case sensitive
        val scanDepth: Int = 4,                    // Scan the latest N messages
        val constantActive: Boolean = false,       // Resident activation (no matching required)
    ) : PromptInjection()
}

/**
 * Lorebook - Organize and manage multiple RegexInjections
 */
@Serializable
data class Lorebook(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val entries: List<PromptInjection.RegexInjection> = emptyList(),
)

/**
 * Check if RegexInjection is triggered
 *
 * @param context The context text to scan
 * @return whether triggered
 */
fun PromptInjection.RegexInjection.isTriggered(context: String): Boolean {
    if (!enabled) return false
    if (constantActive) return true
    if (keywords.isEmpty()) return false

    return keywords.any { keyword ->
        if (useRegex) {
            try {
                val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                Regex(keyword, options).containsMatchIn(context)
            } catch (e: Exception) {
                false
            }
        } else {
            if (caseSensitive) {
                context.contains(keyword)
            } else {
                context.contains(keyword, ignoreCase = true)
            }
        }
    }
}

/**
 * Extract contextual text for matching from the message list
 *
 * @param messages message list
 * @param scanDepth scan depth (last N messages)
 * @return spliced ​​text content
 */
fun extractContextForMatching(
    messages: List<UIMessage>,
    scanDepth: Int
): String {
    return messages
        .takeLast(scanDepth)
        .joinToString("\n") { it.toText() }
}

/**
 * Get all triggered injections, sorted by priority
 *
 * @param injections All injection rules
 * @param context context text
 * @return List of triggered injections, sorted in descending order of priority
 */
fun getTriggeredInjections(
    injections: List<PromptInjection.RegexInjection>,
    context: String
): List<PromptInjection.RegexInjection> {
    return injections
        .filter { it.isTriggered(context) }
        .sortedByDescending { it.priority }
}
