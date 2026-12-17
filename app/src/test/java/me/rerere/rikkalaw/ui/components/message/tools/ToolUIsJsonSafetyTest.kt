package me.rerere.rikkalaw.ui.components.message.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression testing: The JSON shape output by the tool is not trustworthy - the model or upstream may give arbitrary field types, and the output as a whole may also be
 * is plain text. The old version of ShellToolUI.Summary directly calls `JsonElement.getJsonArray` on the tool output, when the content is
 * JsonLiteral throws `IllegalArgumentException: Element class kotlinx.serialization.json.JsonLiteral
 * is not a JsonArray`, the entire chat interface crashes (crash stack: ShellToolUI.Summary → JsonElementKt.getJsonArray).
 * (Note: The current accessor of kotlinx-serialization-json 1.11.0 is `jsonArray` and other attribute forms, and the old client uses
 * Earlier versions of the `getJsonArray()` function form; both throw IllegalArgumentException for type mismatch. )
 *
 * All renderer access to output fields must be null-safe jsonObjectOrNull / jsonArrayOrNull /
 * jsonPrimitiveOrNull, a safe fallback instead of throwing an exception when the types do not match.
 */
class ToolUIsJsonSafetyTest {

    private fun parse(s: String) = Json.parseToJsonElement(s)

    // ---- shellSummaryOf (ShellToolUI.Summary / Preview) ----

    @Test
    fun `shell summary parses normal object output`() {
        val summary = shellSummaryOf(parse("""{"exitCode":0,"stdout":"hello\nworld","stderr":"","timedOut":false}"""))

        assertEquals(0, summary.exitCode)
        assertFalse(summary.timedOut)
        assertEquals("hello\nworld", summary.stdout)
        assertEquals("", summary.stderr)
        assertEquals("hello\nworld", summary.output)
    }

    @Test
    fun `shell summary keeps stdout and stderr separate for the preview`() {
        val summary = shellSummaryOf(parse("""{"stdout":"out","stderr":"err","exitCode":2}"""))

        assertEquals("out", summary.stdout)
        assertEquals("err", summary.stderr)
        assertEquals("out\nerr", summary.output)
    }

    @Test
    fun `shell summary does not throw when the whole output is a plain JSON literal`() {
        // Old crashed input shapes: tool output is plain text, parseToolOutputContent parses it into JsonLiteral,
        // The old code directly throws IllegalArgumentException when calling getJsonArray on content.
        val summary = shellSummaryOf(JsonPrimitive("ls -la"))

        assertNull(summary.exitCode)
        assertFalse(summary.timedOut)
        assertEquals("", summary.output)
    }

    @Test
    fun `shell summary tolerates stdout given as a JSON array`() {
        // The old code assumed stdout/stderr were line arrays; the runtime was actually given strings. Arrays must be safely ignored.
        val content = buildJsonObject {
            put("exitCode", JsonPrimitive(1))
            put("stdout", buildJsonArray { add(JsonPrimitive("line1")); add(JsonPrimitive("line2")) })
        }

        val summary = shellSummaryOf(content)

        assertEquals(1, summary.exitCode)
        assertEquals("", summary.stdout)
        assertEquals("", summary.output)
    }

    @Test
    fun `shell summary tolerates non-object content`() {
        val summary = shellSummaryOf(buildJsonArray { add(JsonPrimitive("x")) })

        assertNull(summary.exitCode)
        assertEquals("", summary.output)
    }

    @Test
    fun `shell summary tolerates null content`() {
        val summary = shellSummaryOf(null)

        assertNull(summary.exitCode)
        assertFalse(summary.timedOut)
        assertEquals("", summary.output)
    }

    // ---- getStringContent (field reading common to all renderers) ----

    @Test
    fun `getStringContent returns null instead of throwing on a JSON literal`() {
        // The direct cause of the old crash: calling getJsonArray on JsonLiteral. Safe version must return null.
        assertNull(JsonPrimitive("plain").getStringContent("stdout"))
        assertNull(JsonPrimitive("plain").getStringContent("exitCode"))
        assertNull(JsonPrimitive("plain").getStringContent("nonexistent"))
    }

    @Test
    fun `getStringContent returns null for non-primitive fields`() {
        val obj = buildJsonObject { put("stdout", buildJsonArray { add(JsonPrimitive("x")) }) }

        assertNull(obj.getStringContent("stdout"))
    }

    // ---- searchItemsOf (SearchWebToolUI.Summary / Preview) ----

    @Test
    fun `search items parses object output`() {
        val items = searchItemsOf(parse("""{"answer":"ok","items":[{"url":"https://a.example"}]}"""))

        assertEquals(1, items.size)
        assertEquals("https://a.example", items[0].getStringContent("url"))
    }

    @Test
    fun `search items falls back to empty for non-object or literal items field`() {
        assertTrue(searchItemsOf(JsonPrimitive("plain text")).isEmpty())
        assertTrue(searchItemsOf(buildJsonArray { add(JsonPrimitive("x")) }).isEmpty())

        val obj = buildJsonObject { put("items", JsonPrimitive("not an array")) }
        assertTrue(searchItemsOf(obj).isEmpty())
    }

    // ---- scrapeUrlsOf / scrapeUrlEntryOf (ScrapeWebToolUI.Preview) ----

    @Test
    fun `scrape urls parses object output`() {
        val urls = scrapeUrlsOf(parse("""{"urls":[{"url":"https://a.example","content":"markdown"}]}"""))

        assertEquals(1, urls.size)
        assertEquals("https://a.example", scrapeUrlEntryOf(urls[0])?.url)
        assertEquals("markdown", scrapeUrlEntryOf(urls[0])?.content)
    }

    @Test
    fun `scrape urls falls back to empty for non-object content or literal urls field`() {
        assertTrue(scrapeUrlsOf(JsonPrimitive("plain text")).isEmpty())
        assertTrue(scrapeUrlsOf(buildJsonArray { add(JsonPrimitive("x")) }).isEmpty())

        val obj = buildJsonObject { put("urls", JsonPrimitive("https://a.example")) }
        assertTrue(scrapeUrlsOf(obj).isEmpty())
    }

    @Test
    fun `scrape url entry skips entries that are not JSON objects`() {
        // When scrape_web outputs urls as an array of strings (which is entirely possible), the entries must be JsonObject to render.
        assertNull(scrapeUrlEntryOf(JsonPrimitive("https://a.example")))
    }

    // ---- Documentation of the root cause of the crash: Accessing array properties of JsonLiteral indeed throws an exception ----

    @Test(expected = IllegalArgumentException::class)
    fun `jsonArray on a JSON literal throws exactly the reported crash`() {
        // Reproduce the core calls of the user's crash stack. The accessor for old clients (kotlinx-serialization < 1.7) is
        // `getJsonArray()` function, error "Element class ... is not a JsonArray"; currently
        // The equivalent in 1.11.0 is the `jsonArray` attribute, which throws the same IllegalArgumentException.
        JsonPrimitive("plain").jsonArray
    }
}
