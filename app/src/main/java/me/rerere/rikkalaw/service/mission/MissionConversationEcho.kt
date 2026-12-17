package me.rerere.rikkalaw.service.mission

import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionStatus
import me.rerere.rikkalaw.data.mission.limits

/**
 * Batch 4 (M102 Feedback ④) - The task is to go to the half where the **source dialogue** is spoken.
 *
 * The whole life of the previous task took place in its own hidden execution session: the user initiated it from the conversation (the new entrance added this time) and then
 * I no longer know where it went, so I can only go to the workbench to dig it up. The echo is the way back:
 *
 * - Mission Start -> "Mission "X"·Round 1" has been started;
 * - Task to be accepted/completed/blocked -> status + result in one sentence + number of products.
 *
 * The landing point uses the `answer = false` channel of `ChatService.sendMessage` (and steer supplementary transcript
 * The same path): Messages enter the session, `origin = APP_REPORT`, **does not trigger model generation**. In other words, the echo is a pure notification.
 * It will not turn the user's conversation into a new request, nor will it burn the token.
 *
 * Idempotent: `missionId + status` is pushed only once ([pushed]) within the process. Choose memory instead of journal because the echo is
 * Derived actions of "Phase Change" - these changes will not be replayed after the process is restarted (the task status has not changed), so persistence is not required
 * Remove the duplicate table; conversely, writing it into the journal will add a lot of echo:REVIEW noise to the timeline.
 * The same state will not be pushed again in the life cycle (REVIEW -> ACTIVE -> REVIEW): the user has already seen it once.
 *
 * There is no task for [me.rerere.rikkalaw.data.mission.MissionLimits.sourceConversationId] (workbench
 
 */
class MissionConversationEcho(
    /** Post an App message to the session (DI connects to ChatService; answer=false semantics). */
    private val post: suspend (conversationId: String, text: String) -> Unit,
) {

    private val pushed = ConcurrentHashMap<String, Boolean>()

    /** The first round of the task starts (called by the creator after `LaunchOutcome.ok`). */
    suspend fun onStarted(mission: MissionEntity, round: Int = 1) {
        val conversationId = mission.sourceConversation() ?: return
        if (!claim(mission.id, KEY_STARTED)) return
        deliver(conversationId, MissionEchoText.started(mission.title, round))
    }

    /**
     * The task enters the final state or waiting state. Only recognize [MissionStatus.REVIEW] / [MissionStatus.DONE] /
     * [MissionStatus.BLOCKED]; Other statuses (ACTIVE / ARCHIVED) do not disturb the user.
     *
     * [summary] is the sentence that has been calculated on the supervisor/details page (summary of mission_report, reason for getting stuck),
     * Only report status when null.
     */
    suspend fun onSettled(mission: MissionEntity, status: MissionStatus, summary: String? = null) {
        if (status != MissionStatus.REVIEW &&
            status != MissionStatus.DONE &&
            status != MissionStatus.BLOCKED
        ) {
            return
        }
        val conversationId = mission.sourceConversation() ?: return
        if (!claim(mission.id, status.name)) return
        // The number of artifacts is right on the task line (+1 for each RunEvent ARTIFACT), so there is no need to check the artifacts table again.
        deliver(
            conversationId,
            MissionEchoText.settled(mission.title, status, summary, mission.artifactCount),
        )
    }

    /** Returns true only the first time "this phase of this task" is seen. */
    private fun claim(missionId: String, key: String): Boolean =
        pushed.putIfAbsent("$missionId:$key", true) == null

    private suspend fun deliver(conversationId: String, text: String) {
        // The failure of the echo must not affect the task itself: if it cannot be submitted, it will be ignored (the user also has the notification bar and workbench).
        runCatching { post(conversationId, text) }
    }

    private fun MissionEntity.sourceConversation(): String? =
        limits.sourceConversationId
            ?.takeIf { it.isNotBlank() && it != conversationId }
            ?.takeIf { raw -> runCatching { Uuid.parse(raw) }.isSuccess }

    private companion object {
        const val KEY_STARTED = "STARTED"
    }
}
