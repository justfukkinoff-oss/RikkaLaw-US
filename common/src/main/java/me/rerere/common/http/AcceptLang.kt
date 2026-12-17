package me.rerere.common.http

import java.util.Locale

/**
 * Utility class for constructing Accept-Language header value.
 *
 * Main features:
 * 1) Supports system language acquisition for Android and JVM environments.
 * 2) Support expanding "zh-CN" to ["zh-CN", "zh"] (configurable).
 * 3) Deduplication and down-weighting to generate q parameters according to priority (IETF RFC 7231).
 * 4) The result is in the form: "zh-CN, zh;q=0.9, en-US;q=0.8, en;q=0.7"
 */
class AcceptLanguageBuilder private constructor(
    private val localesInPreference: List<Locale>,
    private val options: Options
) {

    data class Options(
        /** The maximum number of language tags that can be generated (truncated after deduplication).*/
        val maxLanguages: Int = 6,
        /** Starting from 1.0, q decreases by step size for each subsequent entry (0 < step <= 1).*/
        val qStep: Double = 0.1,
        /** The lower limit of q (inclusive); if it decreases to a lower limit, it will be clamped to the lower limit.*/
        val minQ: Double = 0.1,
        /** Whether to add a "universal language code" for regionalized languages, such as "zh-CN" appended with "zh".*/
        val includeGenericLanguage: Boolean = true,
        /** Whether to deduplicate tags (keep the order of first appearance).*/
        val deduplicate: Boolean = true
    )

    companion object {
        /** Create directly from the JVM (desktop/server) system environment.*/
        fun fromJvmSystem(options: Options = Options()): AcceptLanguageBuilder {
            val primary = Locale.getDefault()
            // JVM usually only provides one main Locale; if you need to customize the list, you can pass in withLocales yourself.
            return AcceptLanguageBuilder(listOf(primary), options)
        }

        /**
         * Created from Android system environment.
         * @param context It is recommended to pass in the application or current context to obtain the user's "in-app language"/system language preferred list
         */
        fun fromAndroid(context: android.content.Context, options: Options = Options()): AcceptLanguageBuilder {
            val locales = systemLocalesAndroid(context)
            return AcceptLanguageBuilder(locales, options)
        }

        /** Created using the caller's custom Locale list (in order of precedence).*/
        fun withLocales(locales: List<Locale>, options: Options = Options()): AcceptLanguageBuilder {
            return AcceptLanguageBuilder(locales, options)
        }

        // Android system Locale list acquisition
        private fun systemLocalesAndroid(context: android.content.Context): List<Locale> {
            val cfg = context.resources.configuration
            return if (android.os.Build.VERSION.SDK_INT >= 24) {
                val list = cfg.locales
                (0 until list.size()).map { idx -> list[idx] }
            } else {
                @Suppress("DEPRECATION")
                listOf(cfg.locale)
            }
        }
    }

    /** Generates the final Accept-Language header value (without the "Accept-Language:" prefix).*/
    fun build(): String {
        // 1) First convert Locale into language tag, and expand "Universal Language Code" as needed
        val tags = mutableListOf<String>()
        for (loc in localesInPreference) {
            val full = toLanguageTagCompat(loc)
            if (full.isNotBlank()) tags += full

            if (options.includeGenericLanguage) {
                val generic = genericLanguageOf(full)
                if (generic != null) tags += generic
            }
        }

        // 2) Remove duplicates (keep the order of first appearance)
        val distinct = if (options.deduplicate) tags.distinct() else tags

        // 3) Truncate
        val limited = distinct.take(options.maxLanguages.coerceAtLeast(1))

        // 4) Assign q value: Do not write q for the first 1.0, and decrease to minQ in steps for the rest.
        val parts = mutableListOf<String>()
        var q = 1.0
        for ((i, tag) in limited.withIndex()) {
            if (i == 0) {
                parts += tag
            } else {
                q = (1.0 - i * options.qStep).coerceAtLeast(options.minQ)
                parts += "$tag;q=${formatQ(q)}"
            }
        }

        return parts.joinToString(separator = ", ")
    }

    // --- Helper methods ---

    private fun toLanguageTagCompat(locale: Locale): String {
        // JVM 7+ provides Locale#toLanguageTag; for security reasons, it is still manual
        val tag = locale.toLanguageTag()
        if (tag.isNotBlank()) return tag

        val language = locale.language ?: return ""
        val country = locale.country
        val variant = locale.variant

        return buildString {
            append(language)
            if (!country.isNullOrBlank()) append("-").append(country)
            if (!variant.isNullOrBlank()) append("-").append(variant)
        }
    }

    /** From "zh-CN" returns "zh"; from "en" returns null (no more general level).*/
    private fun genericLanguageOf(tag: String): String? {
        val idx = tag.indexOf('-')
        if (idx <= 0) return null
        val head = tag.substring(0, idx)
        // Ignore more complex cases like "zh-Hans-CN" and just go back one level
        return if (head.isNotBlank()) head else null
    }

    /** q value format: retain up to 3 decimal places, remove excess 0 and decimal points.*/
    private fun formatQ(value: Double): String {
        val s = String.format(java.util.Locale.ROOT, "%.3f", value)
        return s.trimEnd('0').trimEnd('.')
    }
}

fun main() {
    val builder = AcceptLanguageBuilder.fromJvmSystem()
    println(builder.build())
}
