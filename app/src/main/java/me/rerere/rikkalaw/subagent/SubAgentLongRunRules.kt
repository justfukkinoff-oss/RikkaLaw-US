package me.rerere.rikkalaw.subagent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Subagent rules for long-distance running (capability aligned with Claude Code's SendMessage/parallel fan-out).
 *
 * Both things are **pure functions**, so they can be pinned one by one on the bare JVM (see `SubAgentLongRunRulesTest`):
 *
 * 1. **Continue chat**: A sub-agent that has ended can be pushed another sentence by the same parent conversation, retaining its original context.
 * Tool whitelisting and expert status. In CC this is `SendMessage(agent_id, ...)`.
 * 2. **Parallel fan-out**: Give N independent tasks in one call, and then return together after running in parallel. In CC this is
 * Multiple Task calls concurrently in one message; RikkaLaw’s generation loop is called by the sequential execution tool, so concurrency must be
 * dispatch is provided by itself (see [SubAgentFanoutRules]).
 *
 * Here only judgments such as "can it be continued" and "how to split fan-out's JSON into requests" are included. The real execution is still
 * In [SubAgentEngine] - the rules are testable, the execution is not testable (ChatService is required), the two are separated.
 */
object SubAgentResumeRules {

    /**
     * Status where chat can be continued. Deliberately exclude PENDING / RUNNING (running and pushing again will cause a fight) and CANCELLED
     * (If the user explicitly kills it, it should not be resurrected by a word).
     */
    private val RESUMABLE = setOf(
        SubAgentStatus.SUCCEEDED,
        SubAgentStatus.FAILED,
        SubAgentStatus.TIMED_OUT,
    )

    /** Judgment result of continuing the chat: Yes, or the reason is a human word. */
    sealed interface Verdict {
        object Ok : Verdict
        data class Refused(val code: String, val reason: String) : Verdict
    }

    /**
     * [run] Can the chat be continued now?
     *
     * In addition to the status, it is also required that this run leaves an execution session - without a session, there is no history, and continuing the chat is equivalent to opening a new one.
     * That should go to `subagent_dispatch` instead of `subagent_send`.
     */
    fun canResume(run: SubAgentRun): Verdict {
        if (run.status !in RESUMABLE) {
            return Verdict.Refused(
                "not_terminal",
                "run ${run.id} is ${run.status.name}; only a finished run (SUCCEEDED / FAILED / TIMED_OUT) can be continued",
            )
        }
        if (run.conversationId.isNullOrBlank()) {
            return Verdict.Refused(
                "no_conversation",
                "run ${run.id} has no execution conversation (it was recorded before conversation tracking); dispatch a new task instead",
            )
        }
        return Verdict.Ok
    }

    /**
     * Assemble "continue chatting" into a new run request.
     *
     * Inherit the model/expert/tool ​​whitelist/step limit/thinking depth of the original run - the continuation of the chat is the same sub-agent and continues,
     * It is not a matter of changing the configuration and restarting. The timeout and background switch allow this override (a follow-up question lasts 3 minutes, and the 30 minutes from the previous round should not be reused).
     */
    fun resumeRequest(
        run: SubAgentRun,
        message: String,
        timeoutSeconds: Int? = null,
        runInBackground: Boolean = false,
    ): SubAgentRequest = SubAgentRequest(
        task = message,
        modelId = run.modelId,
        agentName = run.agentName,
        tools = run.tools,
        runInBackground = runInBackground,
        timeoutSeconds = timeoutSeconds ?: run.timeoutSeconds,
        maxTrips = run.maxTrips,
        reasoningLevel = run.reasoningLevel,
        label = run.label,
        // A continued chat no longer re-references the parent conversation's history: its own conversation is history.
        contextRefs = null,
        attachParentMedia = false,
    )
}

/**
 * Analysis and upper limit of fan-out.
 *
 * The shape is deliberately simple - `tasks` is an array of objects, each object is a subset of the parameters of `subagent_dispatch`.
 * Do not write a separate schema for each task, because the model can already write dispatch parameters, and the habit of reusing it is cheaper than remembering two sets.
 */
object SubAgentFanoutRules {

    /** A maximum of several tasks can be fan-out at a time. There are diminishing returns with any more, and the concurrency gate would have queued them up. */
    const val MAX_TASKS: Int = 6

    /** Maximum text limit for a single task (to prevent cramming the entire document into one dispatch). */
    const val MAX_TASK_CHARS: Int = 4_000

    /** Parse the results. */
    sealed interface Plan {
        data class Ok(val requests: List<SubAgentRequest>) : Plan
        data class Invalid(val code: String, val reason: String) : Plan
    }

    /**
     * Parse the `tasks` array in the tool call into a [SubAgentRequest] list.
     *
     * All verifications are done here (quantity, blank, single length), because once concurrent execution starts, failure halfway will only
     * Half the result - I would rather reject the entire batch and let the model be rewritten.
     */
    fun plan(
        tasks: JsonArray?,
        runInBackground: Boolean,
        defaultTimeoutSeconds: Int? = null,
        defaultMaxTrips: Int? = null,
    ): Plan {
        if (tasks == null || tasks.isEmpty()) {
            return Plan.Invalid("missing_tasks", "tasks must be a non-empty array of {task, ...} objects")
        }
        if (tasks.size > MAX_TASKS) {
            return Plan.Invalid(
                "too_many_tasks",
                "tasks has ${tasks.size} entries; at most $MAX_TASKS per fan-out call (split it into two calls)",
            )
        }
        val requests = ArrayList<SubAgentRequest>(tasks.size)
        tasks.forEachIndexed { index, element ->
            val obj = element as? JsonObject
                ?: return Plan.Invalid("invalid_task", "tasks[$index] must be an object")
            val task = obj["task"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (task.isEmpty()) {
                return Plan.Invalid("invalid_task", "tasks[$index].task is required and must not be blank")
            }
            if (task.length > MAX_TASK_CHARS) {
                return Plan.Invalid(
                    "task_too_long",
                    "tasks[$index].task is ${task.length} chars; keep each task under $MAX_TASK_CHARS",
                )
            }
            requests += SubAgentRequest(
                task = task,
                modelId = obj["model_id"]?.jsonPrimitive?.contentOrNull,
                agentName = obj["agent"]?.jsonPrimitive?.contentOrNull,
                tools = null,
                runInBackground = runInBackground,
                noResult = obj["no_result"]?.jsonPrimitive?.booleanOrNull ?: false,
                timeoutSeconds = obj["timeout_seconds"]?.jsonPrimitive?.intOrNull
                    ?: defaultTimeoutSeconds
                    ?: SubAgentDefaults.resolveTimeoutSeconds(null, runInBackground),
                maxTrips = obj["max_trips"]?.jsonPrimitive?.intOrNull
                    ?: defaultMaxTrips
                    ?: SubAgentDefaults.DEFAULT_MAX_TRIPS,
                label = obj["label"]?.jsonPrimitive?.contentOrNull,
            )
        }
        return Plan.Ok(requests)
    }
}
