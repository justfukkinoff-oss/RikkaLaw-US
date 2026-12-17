package me.rerere.rikkalaw.subagent

import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid

/**
 * G-batch second slice — rules for subagent nesting (alignment of Claude Code's depth-capped subagents).
 *
 * The sub-agent in CC can send sub-agent again, and the depth is capped by the configuration (default 3). RikkaLaw was blocked before: `no_recursion` +
 * The `subagent_` prefix is ​​stripped entirely from the subagent tool surface. Now let it be nested into **with a depth upper limit**, the upper limit follows the existing
 * Dispatch the gear - the user still chooses the five-position switch, and does not need to learn a new knob.
 *
 * Here are the pure rules: how to calculate depth and whether it can be sent again. The real interception is in [SubAgentEngine.dispatch] (it still needs to be looked at
 * Whether the caller is a subagent), the tool surface is filtered in [SubAgentSurface].
 *
 * ## Why does the upper limit follow the gear level?
 *
 * A nested sub-agent is headless: it cannot be approved, and the tool is automatically released. So for every additional layer, there is one more layer
 * "Automation where no one is watching". Put the upper limit on a gear that the user already understands (ASSIST = no nesting, NORMAL = two levels),
 * It is less likely to be accidentally opened than placing a separate digital input.
 */
object SubAgentNestingRules {

    /** The user's own session: any layer of dispatch starts from here. */
    const val TOP_LEVEL_DEPTH: Int = 0

    /**
     * Gear → Maximum run depth allowed.
     *
     * - `NEVER` 0: The distribution itself is banned and the depth is meaningless;
     * - `ASSIST` 1: User sessions can directly dispatch sub-agents, but sub-agents cannot be dispatched (= no nesting);
     * - `NORMAL` 2: The sub-agent can send another layer of grand-agent (the default rhythm of CC);
     * - `BURST` 3: One layer deeper for large fans;
     * - `UNLEASHED` 4: Capped, the further you go, the returns will diminish and the risk of loss of control will increase.
     */
    fun capFor(profile: SubAgentDispatchProfile): Int = when (profile) {
        SubAgentDispatchProfile.NEVER -> 0
        SubAgentDispatchProfile.ASSIST -> 1
        SubAgentDispatchProfile.NORMAL -> 2
        SubAgentDispatchProfile.BURST -> 3
        SubAgentDispatchProfile.UNLEASHED -> 4
    }

    /** A child agent dispatched by a run with depth [parentDepth], which is parent + 1. */
    fun childDepth(parentDepth: Int): Int = parentDepth + 1

    /**
     * Can a run with a depth of [parentDepth] now dispatch another one?
     *
     
     * Depth 2 runs can no longer be dispatched.
     */
    fun canSpawn(parentDepth: Int, cap: Int): Boolean = childDepth(parentDepth) <= cap
}

/**
 * Process-level "Which layer of subagent is this session?" table.
 *
 * Depth is only meaningful for the running subagent session: the session itself is persistent, but "what layer is it" only depends on its
 * Only required while the run is alive - when a completed run is continued by `subagent_send`, the depth is restored from the run record.
 *
 * The key is the session id and the value is the depth. No records = not a subagent (user session/cron/workflow).
 * [SubAgentEngine] is written when creating (or continuing) a subagent session and cleared when the run ends.
 */
object SubAgentDepths {

    /**
     * The position of a subagent session in the tree.
     *
     * [rootConversationId] is the root of this tree (user session). The meaning of its existence is **budget**: use the meter to press
     * `parent_run_id` summary, if each layer only remembers its own parent session, the grandfather will not be able to see the grandson's expenses, and the nesting will become a
     * Bypass the orchestration budget. So the whole tree remembers the same root.
     */
    data class Placement(val depth: Int, val rootConversationId: String)

    private val byConversation = ConcurrentHashMap<Uuid, Placement>()

    fun mark(conversationId: Uuid, depth: Int, rootConversationId: String) {
        byConversation[conversationId] = Placement(
            depth = depth.coerceAtLeast(SubAgentNestingRules.TOP_LEVEL_DEPTH),
            rootConversationId = rootConversationId,
        )
    }

    fun placementOf(conversationId: Uuid): Placement? = byConversation[conversationId]

    /** The depth of this session; null = it is not a running subagent session. */
    fun depthOf(conversationId: Uuid): Int? = byConversation[conversationId]?.depth

    fun release(conversationId: Uuid) {
        byConversation.remove(conversationId)
    }

    /** Test hook — never called from production code. */
    fun clearAll() {
        byConversation.clear()
    }
}
