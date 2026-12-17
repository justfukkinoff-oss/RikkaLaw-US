package me.rerere.rikkalaw.ui.pages.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CleanTopBarTokenFormatTest {

    @Test
    fun `chinese keeps the plain number below ten thousand`() {
        assertEquals("0", formatTokensChinese(0L))
        assertEquals("1234", formatTokensChinese(1234L))
        assertEquals("9876", formatTokensChinese(9876L))
        assertEquals("9999", formatTokensChinese(9999L))
    }

    @Test
    fun `chinese counts in wan with up to two decimals and no trailing zeros`() {
        assertEquals("10,000", formatTokensChinese(10_000L))
        assertEquals("143,800", formatTokensChinese(143_793L))
        assertEquals("2.1778 million", formatTokensChinese(2_177_838L))
        assertEquals("100,000", formatTokensChinese(100_000L))
        assertEquals("105,000", formatTokensChinese(105_000L))
        assertEquals("10,500", formatTokensChinese(10_500L))
        // Half-up: 10,050 -> 1,01,000, 10,049,000 -> 1,000.
        assertEquals("10,100", formatTokensChinese(10_050L))
        assertEquals("10,000", formatTokensChinese(10_049L))
        assertEquals("99.9999 million", formatTokensChinese(99_999_900L))
    }

    @Test
    fun `wan that rounds up to ten thousand becomes yi`() {
        assertEquals("100 million", formatTokensChinese(99_999_950L))
        assertEquals("100 million", formatTokensChinese(99_999_999L))
        assertEquals("100 million", formatTokensChinese(99_999_999L, traditional = true))
    }

    @Test
    fun `chinese counts in yi from one hundred million`() {
        assertEquals("100 million", formatTokensChinese(100_000_000L))
        assertEquals("123 million", formatTokensChinese(123_456_789L))
        assertEquals("124 million", formatTokensChinese(123_500_000L))
        assertEquals("2.5 billion", formatTokensChinese(2_500_000_000L))
    }

    @Test
    fun `traditional chinese uses wan and yi in traditional characters`() {
        assertEquals("143,800", formatTokensChinese(143_793L, traditional = true))
        assertEquals("100 million", formatTokensChinese(100_000_000L, traditional = true))
        assertTrue(isTraditionalChineseLocale(Locale.TRADITIONAL_CHINESE))
        assertTrue(isTraditionalChineseLocale(Locale.forLanguageTag("zh-HK")))
        assertFalse(isTraditionalChineseLocale(Locale.SIMPLIFIED_CHINESE))
        assertTrue(isChineseLocale(Locale.SIMPLIFIED_CHINESE))
        assertFalse(isChineseLocale(Locale.US))
    }

    @Test
    fun `token text keeps the unit word and uses compact form outside chinese`() {
        assertEquals(" / 143,800 tokens", cleanTopBarTokenText(143_793L, chinese = true))
        assertEquals(" / 2.1778 million tokens", cleanTopBarTokenText(2_177_838L, chinese = true))
        assertEquals(" / 100 million tokens", cleanTopBarTokenText(100_000_000L, chinese = true))
        assertEquals(" / 143,800 tokens", cleanTopBarTokenText(143_793L, chinese = true, traditional = true))
        assertEquals(" / 29.2K tokens", cleanTopBarTokenText(29_200L, chinese = false))
        assertEquals(" / 512 tokens", cleanTopBarTokenText(512L, chinese = false))
        assertEquals(" / 9876 tokens", cleanTopBarTokenText(9876L, chinese = true))
        assertEquals(" / 0 tokens", cleanTopBarTokenText(0L, chinese = true))
        assertEquals(" / 1 token", cleanTopBarTokenText(1L, chinese = true))
        assertEquals(" / 1 token", cleanTopBarTokenText(1L, chinese = false))
    }
}
