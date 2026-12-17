package me.rerere.rikkalaw.ui.pages.chat

import me.rerere.rikkalaw.costguards.TokenBudgetTracker
import me.rerere.rikkalaw.data.model.Conversation
import me.rerere.rikkalaw.data.usage.TurnFooter
import me.rerere.rikkalaw.ui.pages.stats.formatCompactTokens
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Conversation token consumption shown in the chat top bars (regular and clean layout), summed
 * across all turns and tool calls. The usage ledger ([turnFooters]) is the ground truth (it
 * includes every tool-loop step); [TokenBudgetTracker] is the fallback for legacy or imported
 * conversations without ledger rows.
 */
internal fun conversationUsedTokens(turnFooters: Map<String, TurnFooter>, conversation: Conversation): Long =
    usedTokensOrFallback(
        ledgerTokens = turnFooters.values.mapNotNull { it.usage }.sumOf { it.inputTokens + it.outputTokens },
        fallback = { TokenBudgetTracker.aggregate(conversation).totalTokens },
    )

/** Ledger total when there is one, else the [fallback] estimate. */
internal fun usedTokensOrFallback(ledgerTokens: Long, fallback: () -> Long): Long =
    if (ledgerTokens > 0L) ledgerTokens else fallback()

/** The part of the regular subtitle that may ellipsize: "Assistant / Model". */
internal fun topBarSubtitleName(assistantName: String, modelName: String): String =
    "$assistantName / $modelName"

/**
 * The part of the regular subtitle that must stay whole: " / N token(s)".
 * The regular bar draws this as its own text so ellipsis on the name cannot clip the count.
 * Unlike [cleanTopBarTokenText], this keeps the raw number — the regular bar's existing format.
 */
internal fun topBarTokenSuffix(usedTokens: Long): String =
    " / $usedTokens ${tokenUnit(usedTokens)}"

/**
 * "Assistant / Model / N tokens", the subtitle line of the regular chat top bar.
 * Equal to [topBarSubtitleName] + [topBarTokenSuffix]. The bar renders those two pieces
 * separately so a long assistant or model name cannot ellipsize the count away.
 */
internal fun topBarSubtitle(assistantName: String, modelName: String, usedTokens: Long): String =
    topBarSubtitleName(assistantName, modelName) + topBarTokenSuffix(usedTokens)

/**
 * The unit word after a token count: "token" for exactly one, "tokens" otherwise (0, 2, and
 * every Wan / Billion / K value). The word stays English in every locale, as before.
 */
internal fun tokenUnit(count: Long): String = if (count == 1L) "token" else "tokens"

/**
 * Token part of the clean-layout subtitle, " / N tokens", kept as its own text so a long model
 * name cannot ellipsize the count away. Chinese locales count in ten thousand / billion ([formatTokensChinese],
 * ten thousand / billion when [traditional]); others use the compact K / M form of the statistics page
 * ([formatCompactTokens]).
 */
internal fun cleanTopBarTokenText(usedTokens: Long, chinese: Boolean, traditional: Boolean = false): String {
    val count = if (chinese) formatTokensChinese(usedTokens, traditional) else formatCompactTokens(usedTokens)
    return " / $count ${tokenUnit(usedTokens)}"
}

/** Whether [locale] reads Chinese, and whether in traditional characters (zh-TW, zh-HK, zh-Hant). */
internal fun isChineseLocale(locale: Locale): Boolean = locale.language == "zh"

internal fun isTraditionalChineseLocale(locale: Locale): Boolean =
    isChineseLocale(locale) && (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO"))

/**
 * [count] the Chinese way: the plain number below 10000, then ten thousand (10^4) and billion (10^8) with up to
 * two decimals (half-up) and no trailing zeros, e.g. 143793 -> "143,800", 100000 -> "100,000".
 * A ten thousand value that rounds up to 10000 is shown as billion instead ("100 million", never "100 million").
 */
internal fun formatTokensChinese(count: Long, traditional: Boolean = false): String {
    if (count < 10_000L) return count.toString()
    val wan = scaled(count, 10_000L)
    if (wan < BigDecimal(10_000)) return plain(wan) + if (traditional) "ten thousand" else "Ten thousand"
    return plain(scaled(count, 100_000_000L)) + if (traditional) "billion" else "100 million"
}

private fun scaled(count: Long, unit: Long): BigDecimal =
    BigDecimal.valueOf(count).divide(BigDecimal.valueOf(unit), 2, RoundingMode.HALF_UP)

private fun plain(value: BigDecimal): String = value.stripTrailingZeros().toPlainString()
