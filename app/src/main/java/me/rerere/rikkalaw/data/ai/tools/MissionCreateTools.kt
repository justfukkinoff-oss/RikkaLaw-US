package me.rerere.rikkalaw.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkalaw.service.mission.MissionCreationService
import kotlin.uuid.Uuid

/**
 * Model-initiated missions: the missing half of the workbench.
 *
 * Until now a long task could only start when the user opened the workbench and filled a form.
 * That is backwards for an agent: by the time the model has understood a request like "Put this set
 * The manuscript will be compiled into an e-book and sent to me when completed." it is the actor that knows the work is multi-step. `mission_create`
 * lets it start the same first-class mission a human would, with a goal, acceptance criteria and
 * a workflow — and then answer the user in one line instead of pretending the whole thing will
 * happen inside this turn.
 *
 * Deliberate limits:
 * - Registered only outside a mission round, so a mission cannot spawn missions recursively.
 * - The tool asks for approval (when the user's approval mode asks at all), because starting a
 *   background run spends tokens after the current turn ends.
 * - It never binds the CURRENT conversation: a mission gets its own execution conversation, so
 *   launching it cannot hijack or race the turn that is still generating.
 */
fun createMissionCreateTool(
    creation: MissionCreationService,
    assistantId: Uuid,
    /** The assistant's workspace, if it has one; null lets the service use the default. */
    workspaceId: String?,
): Tool = Tool(
    name = "mission_create",
    description = """
        Create a background mission and start the first round immediately. The task will have an independent session, workspace and timeline, can continue to run after the current round of dialogue, automatically resume, and notify the user when completed.

        When to use:
        - What users want is work that is multi-step, takes a long time, and requires continuous output or background advancement (writing projects, research reports, complete code transformation, batch sorting, material production, etc.).
        - The work obviously cannot be completed in the current round, or the status (documents, acceptance checklist, progress) needs to be maintained across rounds.
        - The user clearly said "start a task", "do it in the background", "do it slowly" and "let me know when it's done".

        When not to use:
        - Questions that can be answered in one sentence, single query, and single file editing.
        - The user starts background work that consumes a large amount of tokens without authorization.

        After calling: Use one or two sentences to tell the user the task title, whether it has been started (or not started), and the results will appear on the workbench; do not repeat all the details of the task in the text.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("title", buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put("description", JsonPrimitive("The task title should be short and identifiable, such as \"Completing the 'XX' e-book\"."))
                })
                put("goal", buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put("description", JsonPrimitive("To achieve the results, clearly describe the background, scope, constraints and deliverable location."))
                })
                put("acceptance", buildJsonObject {
                    put("type", JsonPrimitive("array"))
                    put("description", JsonPrimitive("There are 2-6 checkable acceptance criteria; each must be able to be physically inspected."))
                    put("items", buildJsonObject { put("type", JsonPrimitive("string")) })
                })
                put("workflow", buildJsonObject {
                    put("type", JsonPrimitive("string"))
                    put("description", JsonPrimitive(
                        "Optional. Built-in process name (coding/bugfix/visual/writing/research/media/automation)," +
                            "The name of the process file in the workspace, or leave it blank to let the execution wheel choose it."
                    ))
                })
                put("start_now", buildJsonObject {
                    put("type", JsonPrimitive("boolean"))
                    put("description", JsonPrimitive("Whether to start the first round immediately, default true. Pass false when the user only wants to create a project first."))
                })
            },
            required = listOf("title", "goal"),
        )
    },
    // A background run outlives the turn; in SEMI/MANUAL modes the user should see it before it
    // starts spending. AUTO mode approves it like any other tool.
    needsApproval = { true },
    execute = { args ->
        val params = runCatching { args.jsonObject }.getOrNull()
        if (params == null) {
            return@Tool listOf(UIMessagePart.Text(errorJson("invalid_arguments", "arguments must be an object")))
        }
        val title = params["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val goal = params["goal"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isBlank() || goal.isBlank()) {
            return@Tool listOf(
                UIMessagePart.Text(
                    errorJson("missing_fields", "title and goal are required and must not be blank")
                )
            )
        }
        val acceptance = params["acceptance"]
            ?.takeIf { it is JsonArray }
            ?.jsonArray
            ?.mapNotNull { element -> element.jsonPrimitive.contentOrNull?.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val workflow = params["workflow"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        val startNow = params["start_now"]?.jsonPrimitive?.booleanOrNull ?: true

        val outcome = runCatching {
            creation.createAndStart(
                MissionCreationService.Request(
                    title = title,
                    goal = goal,
                    acceptance = acceptance,
                    workflow = workflow,
                    workspaceId = workspaceId,
                    assistantId = assistantId.toString(),
                    startNow = startNow,
                )
            )
        }.getOrElse { error ->
            return@Tool listOf(
                UIMessagePart.Text(
                    errorJson("mission_create_failed", error.message ?: error::class.simpleName.orEmpty())
                )
            )
        }

        val payload = buildJsonObject {
            put("mission_id", JsonPrimitive(outcome.mission.id))
            put("title", JsonPrimitive(outcome.mission.title))
            put("workspace_id", JsonPrimitive(outcome.workspaceId))
            put("started", JsonPrimitive(outcome.started))
            outcome.workflowPath?.let { put("workflow", JsonPrimitive(it)) }
            outcome.launchError?.let { put("launch_error", JsonPrimitive(it)) }
            put(
                "note",
                JsonPrimitive(
                    if (outcome.started) {
                        "The task has been created and the first round has started, and the results will appear in the workbench; please inform the user in one or two sentences and do not repeat the details."
                    } else {
                        "The task was created but not started (start_now=false, or the first round of startup failed). Please inform the user of the current status."
                    }
                )
            )
        }
        listOf(UIMessagePart.Text(payload.toString()))
    },
)

private fun errorJson(code: String, detail: String): String = buildJsonObject {
    put("error", JsonPrimitive(code))
    put("detail", JsonPrimitive(detail))
}.toString()
