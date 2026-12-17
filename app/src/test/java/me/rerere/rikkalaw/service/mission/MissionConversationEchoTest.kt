package me.rerere.rikkalaw.service.mission

import kotlinx.coroutines.runBlocking
import me.rerere.rikkalaw.data.mission.MissionEntity
import me.rerere.rikkalaw.data.mission.MissionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The idempotence of echo and "no sound without source". There are two consequences of getting it wrong here: screen swiping (repeated push in the same state) and fright
 * (Old tasks suddenly start inserting messages into conversations).
 */
class MissionConversationEchoTest {

    private class Recorder {
        val sent = mutableListOf<Pair<String, String>>()
        suspend fun post(conversationId: String, text: String) {
            sent += conversationId to text
        }
    }

    private val sourceConversationId = "11111111-1111-1111-1111-111111111111"
    private val missionConversationId = "22222222-2222-2222-2222-222222222222"

    /**
     * limits_json only writes this key: `MissionLimits`. The other fields have default values, which are automatically completed during deserialization;
     * There is no such key in the old task's row - that is the semantics of "no source".
     */
    private fun mission(
        id: String = "m-1",
        title: String = "Sort out the contract",
        sourceId: String? = sourceConversationId,
        artifacts: Int = 0,
    ) = MissionEntity(
        id = id,
        title = title,
        conversationId = missionConversationId,
        artifactCount = artifacts,
        limitsJson = sourceId?.let { "{\"sourceConversationId\":\"$it\"}" },
        createdAt = 1L,
        updatedAt = 1L,
    )

    @Test
    fun `started is echoed once into the source conversation`() = runBlocking {
        val recorder = Recorder()
        val echo = MissionConversationEcho(recorder::post)
        val m = mission()

        echo.onStarted(m)
        echo.onStarted(m)

        assertEquals(1, recorder.sent.size)
        assertEquals(sourceConversationId, recorder.sent.single().first)
        assertTrue(recorder.sent.single().second.contains("Started the task "Contract Sorting" · Round 1"))
    }

    @Test
    fun `each settled status is echoed once, and repeats are dropped`() = runBlocking {
        val recorder = Recorder()
        val echo = MissionConversationEcho(recorder::post)

        echo.onSettled(mission(artifacts = 3), MissionStatus.REVIEW, "There is still one section left to finish.")
        echo.onSettled(mission(artifacts = 3), MissionStatus.REVIEW, "There is still one section left to finish.")
        echo.onSettled(mission(artifacts = 3), MissionStatus.DONE, "Completed all chapters")
        echo.onSettled(mission(artifacts = 3), MissionStatus.DONE, "Repeating signal")

        assertEquals(2, recorder.sent.size)
        assertTrue(recorder.sent[0].second.contains("Waiting for your acceptance"))
        assertTrue(recorder.sent[0].second.contains("There is still one section left to finish."))
        assertTrue(recorder.sent[1].second.contains("Completed"))
        assertTrue("Number of products to be reported", recorder.sent[1].second.contains("Products 3"))
    }

    @Test
    fun `a mission without a source conversation stays silent`() = runBlocking {
        val recorder = Recorder()
        val echo = MissionConversationEcho(recorder::post)

        echo.onStarted(mission(sourceId = null))
        echo.onSettled(mission(sourceId = null), MissionStatus.DONE, "done")

        assertTrue("Old tasks/tasks created by the workbench are not allowed to echo", recorder.sent.isEmpty())
    }

    @Test
    fun `ACTIVE and ARCHIVED are not worth a message`() = runBlocking {
        val recorder = Recorder()
        val echo = MissionConversationEcho(recorder::post)
        val m = mission()

        echo.onSettled(m, MissionStatus.ACTIVE)
        echo.onSettled(m, MissionStatus.ARCHIVED)

        assertTrue(recorder.sent.isEmpty())
    }

    @Test
    fun `a broken source id is ignored instead of throwing`() = runBlocking {
        val recorder = Recorder()
        val echo = MissionConversationEcho(recorder::post)
        val m = mission(sourceId = "not-a-uuid")

        echo.onStarted(m)

        assertTrue(recorder.sent.isEmpty())
    }

    @Test
    fun `a failing post never escapes`() = runBlocking {
        val echo = MissionConversationEcho(post = { _, _ -> error("conversation deleted") })
        // It passes even if it is not thrown: the failure of the echo does not affect the task itself
        echo.onStarted(mission())
        echo.onSettled(mission(), MissionStatus.DONE, "done")
    }

    @Test
    fun `settled text must not start with an empty title`() = runBlocking {
        val recorder = Recorder()
        val echo = MissionConversationEcho(recorder::post)
        echo.onSettled(mission(title = "  "), MissionStatus.BLOCKED, null)

        val text = recorder.sent.single().second
        assertTrue(text.contains("Unnamed task"))
        assertFalse(text.contains("\"\""))
    }
}
