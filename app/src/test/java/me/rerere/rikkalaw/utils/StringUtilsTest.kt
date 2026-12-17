package me.rerere.rikkalaw.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StringUtilsTest {

    @Test
    fun `extract chinese double quotes`() {
        assertEquals(listOf("Hello"), "He said "Hello"".extractQuotedContent())
    }

    @Test
    fun `extract chinese single quotes`() {
        assertEquals(listOf("world"), "The title is 'World'".extractQuotedContent())
    }

    @Test
    fun `extract english double quotes`() {
        assertEquals(listOf("hello"), "he said \"hello\"".extractQuotedContent())
    }

    @Test
    fun `extract english single quotes`() {
        assertEquals(listOf("world"), "title is 'world'".extractQuotedContent())
    }

    @Test
    fun `extract corner brackets`() {
        assertEquals(listOf("Hello"), "He said "Hello"".extractQuotedContent())
    }

    @Test
    fun `extract white corner brackets`() {
        assertEquals(listOf("world"), "The title is "The World"".extractQuotedContent())
    }

    @Test
    fun `extract multiple quotes`() {
        assertEquals(
            listOf("Hello", "world"),
            ""hello" and 'world'".extractQuotedContent(),
        )
    }

    @Test
    fun `blank content is ignored`() {
        assertTrue("“” \"\" '  '".extractQuotedContent().isEmpty())
    }

    @Test
    fun `no quotes returns empty`() {
        assertTrue("without any quotes".extractQuotedContent().isEmpty())
    }

    @Test
    fun `extract as text joins with separator`() {
        assertEquals("Hello\n world", ""Hello World'".extractQuotedContentAsText())
    }

    @Test
    fun `extract as text returns null when empty`() {
        assertNull("no quotes".extractQuotedContentAsText())
    }

    @Test
    fun `remove english brackets`() {
        assertEquals("Hello World", "Hello (narration) world".removeBracketedContent())
    }

    @Test
    fun `remove chinese brackets`() {
        assertEquals("Hello World", "Hello (narration) world".removeBracketedContent())
    }

    @Test
    fun `remove multiple brackets`() {
        assertEquals("Hello World", "Hello (note) world (note)".removeBracketedContent())
    }

    @Test
    fun `remove brackets keeps outside text trimmed`() {
        assertEquals("Hello", "(narrator) Hello ".removeBracketedContent())
    }

    @Test
    fun `remove brackets does not cross bracket boundaries`() {
        assertEquals("ac", "a(b)c".removeBracketedContent())
    }

    @Test
    fun `remove brackets returns null when all removed`() {
        assertNull("(all narration)".removeBracketedContent())
    }

    @Test
    fun `remove brackets returns null for blank result`() {
        assertNull("(narration) ".removeBracketedContent())
    }

    @Test
    fun `no brackets returns original text`() {
        assertEquals("no brackets", "no brackets".removeBracketedContent())
    }
}
