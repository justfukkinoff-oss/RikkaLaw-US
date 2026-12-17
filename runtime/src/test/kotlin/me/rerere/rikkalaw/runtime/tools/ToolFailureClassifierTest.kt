package me.rerere.rikkalaw.runtime.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch I - Determination rules for failure attribution. If you make a mistake here, you will have the wrong conclusion to "fix" a non-existent problem in the next round.
 * Therefore, each branch is nailed, especially several sequences that are easy to swallow each other: missing dependencies vs. paths that do not exist, connection failures vs. 404.
 */
class ToolFailureClassifierTest {

    @Test
    fun `plain success is not a failure`() {
        assertNull(ToolFailureClassifier.detect("""{"path":"/workspace/a.md","sizeBytes":120}"""))
        assertNull(ToolFailureClassifier.detect("ok, done"))
        assertNull(ToolFailureClassifier.detect(""))
    }

    @Test
    fun `error envelope is detected with its code`() {
        val failure = ToolFailureClassifier.detect("""{"error":"permission_denied","detail":"EACCES: /sdcard/x"}""")
        assertNotNull(failure)
        assertEquals(ToolFailureKind.PERMISSION, failure!!.kind)
        assertTrue(failure.detail.contains("EACCES"))
    }

    @Test
    fun `success false is a failure even without an error code`() {
        val failure = ToolFailureClassifier.detect("""{"success":false,"detail":"connection refused"}""")
        assertEquals(ToolFailureKind.NETWORK, failure?.kind)
    }

    @Test
    fun `text errors are recognised`() {
        assertEquals(
            ToolFailureKind.TIMEOUT,
            ToolFailureClassifier.detect("Error: request timed out after 30s")?.kind,
        )
        assertNull("Normal text should not be treated as errors", ToolFailureClassifier.detect("Errors: 0 warnings: 2"))
    }

    @Test
    fun `missing dependency wins over generic not found`() {
        assertEquals(
            ToolFailureKind.ENVIRONMENT,
            ToolFailureClassifier.classifyText("bash: pytest: command not found"),
        )
    }

    @Test
    fun `connection failure wins over not found`() {
        assertEquals(
            ToolFailureKind.NETWORK,
            ToolFailureClassifier.classifyText("Could not resolve host: api.example.com"),
        )
        assertEquals(
            ToolFailureKind.NETWORK,
            ToolFailureClassifier.classifyText("SSL handshake failed"),
        )
    }

    @Test
    fun `file not found stays not found`() {
        assertEquals(
            ToolFailureKind.NOT_FOUND,
            ToolFailureClassifier.classifyText("no such file or directory: /workspace/report.md"),
        )
    }

    @Test
    fun `auth before permission`() {
        assertEquals(
            ToolFailureKind.AUTH,
            ToolFailureClassifier.classifyText("401 unauthorized: invalid api key"),
        )
    }

    @Test
    fun `cancellation and timeout are distinguished`() {
        assertEquals(ToolFailureKind.CANCELLED, ToolFailureClassifier.classifyText("job aborted by user"))
        assertEquals(ToolFailureKind.TIMEOUT, ToolFailureClassifier.classifyText("Timeout not completed"))
    }

    @Test
    fun `parameter errors are the last resort`() {
        assertEquals(
            ToolFailureKind.PARAMETER,
            ToolFailureClassifier.classifyText("invalid argument: path is required"),
        )
        assertEquals(ToolFailureKind.UNKNOWN, ToolFailureClassifier.classifyText("something odd happened"))
    }

    @Test
    fun `summary counts non unknown kinds`() {
        val text = ToolFailureClassifier.summarize(
            listOf(
                ToolFailureKind.NETWORK,
                ToolFailureKind.NETWORK,
                ToolFailureKind.PERMISSION,
                ToolFailureKind.UNKNOWN,
            )
        )
        assertEquals("Network × 2, permission × 1", text)
        assertEquals("", ToolFailureClassifier.summarize(listOf(ToolFailureKind.UNKNOWN)))
    }

    @Test
    fun `detail is clipped so a run event payload stays small`() {
        val long = "x".repeat(1_000)
        val failure = ToolFailureClassifier.detect("""{"error":"boom","detail":"$long"}""")
        assertTrue(failure!!.detail.length <= ToolFailureClassifier.MAX_DETAIL_CHARS)
    }
}
