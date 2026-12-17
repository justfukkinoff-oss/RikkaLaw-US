package me.rerere.rikkalaw.data.ai

import me.rerere.rikkalaw.data.ai.tools.LocalToolOption
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.rikkalaw.data.ai.tools.InstanceFilterRuntime
import me.rerere.rikkalaw.data.ai.tools.InstanceToolFilter
import me.rerere.rikkalaw.data.ai.tools.LocalToolGates
import me.rerere.rikkalaw.data.ai.tools.LocalTools
import me.rerere.rikkalaw.data.ai.tools.ToolInvocationContext
import me.rerere.rikkalaw.data.ai.tools.ToolInvocationContexts
import me.rerere.rikkalaw.data.model.Assistant
import me.rerere.rikkalaw.data.runtime.InstanceRuntimeSnapshot
import kotlin.uuid.Uuid

/**
 * P2-01 — the single tool-surface assembly point.
 *
 * ## Why
 *
 * The app used to call `localTools.getTools(assistant.localTools, …)` from six places
 * (workflow fire, cron direct mode, the fast-path router, the rerun/regenerate rebuild, the
 * normal chat turn, and the legacy tool factory), and each one hand-built its own
 * [ToolInvocationContext]. Two consequences, both observed:
 *
 *  1. **Context drift** — a new field (T-04, T-09, the `show_image` modality fix) had to be
 *     threaded through five hand-written literals; miss one and that path silently offers a
 *     different surface than the others.
 *  2. **Surface drift** — a change to *which* options a path assembles had no single owner.
 *
 * [resolve] is now the only caller of `LocalTools.getTools` in the app, and the context
 * factories below are the only place a context literal is produced
 * ([ToolInvocationContexts] holds the actual field values). A future semantic change — the
 * P2-02 per-tool filter, the P2-04 independent sub-agent surface, an extra context field —
 * lands here and is correct at every call site by construction.
 *
 * ## Not (yet) covered
 *
 * This resolves the **local tool face**. The wider chat surface that `ChatService` builds on
 * top of it (workspace / cold-memory / skill / MCP / compaction tools) still has two assembly
 * sites there; unifying those is a follow-up, deliberately kept out of this zero-behaviour
 * refactor.
 */
object ToolSurfaceResolver {

    /** Option groups every assistant receives regardless of its saved tool selection. */
    val ALWAYS_ON: List<LocalToolOption> = listOf(LocalToolOption.LegalResearch)

    fun withLegalCore(options: List<LocalToolOption>): List<LocalToolOption> =
        (options + ALWAYS_ON).distinct()

    /**
     * The ONE place the app asks [LocalTools] for a surface. `assistant.localTools` is the
     * canonical option list for every caller (headless paths included — they pass the
     * assistant the run belongs to).
     */
    fun resolve(
        localTools: LocalTools,
        assistant: Assistant,
        context: ToolInvocationContext,
    ): List<Tool> = localTools.getTools(
        // RikkaLaw: the legal record / research / drafting tools are part of the product, not
        // an opt-in group — every assistant (and every surface derived from it) gets them.
        options = InstanceToolFilter.effective(
            options = LocalToolGates.effective(withLegalCore(assistant.localTools)),
            instances = InstanceRuntimeSnapshot.current,
            mode = InstanceFilterRuntime.mode,
        ),
        invocationContext = context,
        // P2-02 - the per-tool deny-list rides along with the option list it refines.
        disabledToolNames = assistant.disabledLocalTools,
    )

    /**
     * Interactive turn / tool-loop / rerun rebuild — the model is about to receive these
     * schemas, so the modality and both sub-agent gates come from the assistant + model.
     */
    fun chatContext(
        assistant: Assistant,
        conversationId: Uuid,
        model: Model,
        isHeadless: Boolean,
        appPlaybook: (suspend (fileName: String) -> String?)? = null,
    ): ToolInvocationContext = ToolInvocationContexts.chat(
        assistantId = assistant.id.toString(),
        conversationId = conversationId.toString(),
        isHeadless = isHeadless,
        // show_image keys its result envelope off this — a text-only model gets told it
        // cannot see the image instead of confabulating one.
        modelCanSeeImages = Modality.IMAGE in model.inputModalities,
        // generate_video keys its result envelope off this the same way.
        modelCanSeeVideos = Modality.VIDEO in model.inputModalities,
        // T-04 / (4) — gates subagent_dispatch's `include_recent_turns` parameter.
        subAgentContextRefsEnabled = assistant.enableSubAgentContextRefs,
        // T-09 / (8) — gates subagent_dispatch's `tools` parameter (schema AND behaviour).
        subAgentToolSurfaceEnabled = assistant.enableSubAgentToolSurface,
        // Screen-automation experience memory: the cold-memory reader for an app's playbook.
        // Supplied by ChatService (which owns the workspace binding); null keeps the tool
        // results exactly as they were when cold memory is off.
        appPlaybook = appPlaybook,
    )

    /** Phase 16 fast-path router — tools are executed, never shown to a model. */
    fun fastPathContext(
        assistant: Assistant,
        conversationId: Uuid,
    ): ToolInvocationContext = ToolInvocationContexts.fastPath(
        assistantId = assistant.id.toString(),
        conversationId = conversationId.toString(),
        subAgentToolSurfaceEnabled = assistant.enableSubAgentToolSurface,
    )

    /** Workflow fire / cron direct mode — no conversation, no model, guard is on. */
    fun headlessContext(assistantId: Uuid): ToolInvocationContext =
        ToolInvocationContexts.headless(assistantId.toString())

    /**
     * The historical `getTools(options)` shape: no context at all. Kept as a named constant so
     * a "contextless" caller reads as a deliberate choice rather than a forgotten argument.
     */
    val contextless: ToolInvocationContext = ToolInvocationContext.EMPTY
}
