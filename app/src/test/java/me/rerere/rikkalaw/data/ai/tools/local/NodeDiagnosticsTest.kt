package me.rerere.rikkalaw.data.ai.tools.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the "did you mean these?" ranking behind a `no_match`. The point of the feature is to stop
 * a run from stalling on one wrong guess, so what matters is that a near-miss ranks first and
 * that unrelated labels never show up as suggestions.
 */
class NodeDiagnosticsTest {

    @Test
    fun `an exact value is a perfect match`() {
        assertEquals(1.0, NodeDiagnostics.similarity("send", "send"), 0.0001)
        assertEquals(1.0, NodeDiagnostics.similarity("Send", "send"), 0.0001)
    }

    @Test
    fun `containment beats an unrelated neighbour`() {
        // "Send message" contains the wanted "Send"; "Cancel" has nothing in common with it.
        assertTrue(NodeDiagnostics.similarity("send", "Send message") > 0.7)
        assertTrue(NodeDiagnostics.similarity("send", "Cancel") < NodeDiagnostics.MIN_SCORE)
    }

    @Test
    fun `works for latin labels too`() {
        assertTrue(NodeDiagnostics.similarity("Send", "Send message") > 0.7)
        assertTrue(NodeDiagnostics.similarity("Send", "Cancel") < NodeDiagnostics.MIN_SCORE)
    }

    @Test
    fun `blank input never matches`() {
        assertEquals(0.0, NodeDiagnostics.similarity("", "send"), 0.0001)
        assertEquals(0.0, NodeDiagnostics.similarity("Send", "   "), 0.0001)
    }

    @Test
    fun `ranking puts the closest value first and keeps indices valid`() {
        val values = listOf("Cancel", "Send message", "share")

        val ranked = NodeDiagnostics.rank("send", values)

        assertEquals(1, ranked.first().index)
        assertEquals("Send message", ranked.first().value)
        // Never suggests something below the usefulness floor.
        assertTrue(ranked.none { it.value == "Cancel" || it.value == "share" })
    }

    @Test
    fun `ranking is capped, de-duplicated and deterministic on ties`() {
        val values = List(10) { "Send$it" } + listOf("Send 0")

        val ranked = NodeDiagnostics.rank("send", values, limit = 3)

        assertTrue(ranked.size <= 3)
        assertEquals(ranked.map { it.value }.distinct().size, ranked.size)
        // Same input, same answer.
        assertEquals(ranked, NodeDiagnostics.rank("send", values, limit = 3))
    }
}
