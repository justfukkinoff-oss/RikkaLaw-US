package me.rerere.rikkalaw.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart

/** The statuses `mission_report` accepts. */
private val MISSION_REPORT_STATUSES: Set<String> = setOf("done", "blocked", "progress")

/**
 * B3 (Batch A · Mission Runtime) — `mission_report`, the signal tool the model calls from
 * inside a mission round to tell the runtime where it stands.
 *
 * This is only the model-facing half: the tool validates the call and hands
 * `(status, note)` to the [report] lambda, returning its string verbatim. Persisting the
 * call — writing a `NOTE` run event with `title = "mission_report: <status>"` and
 * payload `{"mission_signal":"<status>","note":"..."}`, plus the mission-binding columns
 * — is the assembly site's job, not this file's. The mission supervisor consumes those
 * events by exact title match (`mission_report: done` / `mission_report: blocked`), so
 * the persistence side must keep that format.
 *
 * Statuses:
 * - `done` — the mission is complete (note carries the delivery summary);
 * - `blocked` — genuinely stuck, needs the user (decision / permission / information);
 * - `progress` — a stage-level progress note.
 *
 * An unknown/missing `status` is rejected with a compact JSON error envelope and never
 * reaches [report], so a malformed call cannot be mistaken for a real signal.
 *
 * @param report sink handed `(status, note)` when the call is valid; returns the string
 *   the model sees (built by the assembly site).
 */
fun buildMissionReportTool(
    report: suspend (status: String, note: String?, goals: List<Int>) -> String,
): Tool = Tool(
    name = "mission_report",
    description = buildString {
        append(
            """
            Report execution status to the system in task mode (only used in task execution sessions).

            - done: The task has been completed. The call must be accompanied by a delivery summary (note: what was done, where is the product). done must be called when the task is completed.
            - blocked: really stuck, user decision/permission/information required. The reason must be stated in the note when calling. blocked must be called when stuck.
            - progress: staged progress record (optional; note simply describes the progress of this round).

            done must be called when done; blocked must be called when stuck. The system will use this to determine whether the task is completed, whether to stop waiting for the user, and whether it needs to automatically continue.
            """.trimIndent()
        )
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put(
                    "status",
                    buildJsonObject {
                        put("type", "string")
                        put(
                            "enum",
                            buildJsonArray {
                                add(JsonPrimitive("done"))
                                add(JsonPrimitive("blocked"))
                                add(JsonPrimitive("progress"))
                            },
                        )
                        put(
                            "description",
                            "done=task completed (with delivery summary); blocked=stuck and requiring user intervention (explain the reason); progress=phased progress.",
                        )
                    },
                )
                put(
                    "note",
                    buildJsonObject {
                        put("type", "string")
                        put(
                            "description",
                            "Remark. When done, give a summary of the delivery; when blocked, give the reason; when progress is used, a brief description of the progress can be omitted.",
                        )
                    },
                )
                put(
                    "goals",
                    buildJsonObject {
                        put("type", "array")
                        put(
                            "description",
                            "Only used when done: the serial number of the goal actually achieved this time (starting from 0, corresponding to the task goal list)." +
                                "Omitting or leaving blank means all goals are achieved.",
                        )
                        put(
                            "items",
                            buildJsonObject { put("type", "integer") },
                        )
                    },
                )
            },
            required = listOf("status"),
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val status = params["status"]?.jsonPrimitive?.contentOrNull
        if (status == null || status !in MISSION_REPORT_STATUSES) {
            listOf(
                UIMessagePart.Text(
                    buildJsonObject {
                        put("error", "invalid_status")
                        put(
                            "detail",
                            "status must be one of done|blocked|progress; got: ${status ?: "null"}",
                        )
                    }.toString()
                )
            )
        } else {
            val note = params["note"]?.jsonPrimitive?.contentOrNull
            val goals = params["goals"]
                ?.takeIf { it is JsonArray }
                ?.let { it as JsonArray }
                ?.mapNotNull { it.jsonPrimitive.intOrNull }
                ?: emptyList()
            listOf(UIMessagePart.Text(report(status, note, goals)))
        }
    },
)
