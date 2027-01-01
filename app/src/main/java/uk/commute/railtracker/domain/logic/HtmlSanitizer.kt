package uk.commute.railtracker.domain.logic

/**
 * Safely strips HTML tags and decodes common HTML entities from NRCC disruption banners.
 * Pure Kotlin implementation so it works identically on Android runtime and JVM unit tests.
 */
object HtmlSanitizer {
    private val SCRIPT_OR_STYLE_REGEX = Regex(
        "<(script|style)[^>]*>.*?</\\1>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val BLOCK_BREAK_REGEX = Regex("<\\s*(br|/p|/div|/li)\\s*/?>", RegexOption.IGNORE_CASE)
    private val TAG_REGEX = Regex("<[^>]+>")
    private val ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);")
    private val MULTI_WHITESPACE_REGEX = Regex("[ \\t\\r]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{2,}")

    private val NAMED_ENTITIES = mapOf(
        "nbsp" to " ",
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "ndash" to "–",
        "mdash" to "—",
        "pound" to "£",
    )

    fun stripHtml(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var text = SCRIPT_OR_STYLE_REGEX.replace(raw, " ")
        text = BLOCK_BREAK_REGEX.replace(text, "\n")
        text = TAG_REGEX.replace(text, "")
        text = decodeEntitiesOnce(text)
        text = MULTI_WHITESPACE_REGEX.replace(text, " ")
        text = text.lines().joinToString("\n") { it.trim() }
        text = MULTI_NEWLINE_REGEX.replace(text, "\n")
        return text.trim()
    }

    /**
     * Single-pass entity decoder (L3): prevents double-decoding (e.g. `&amp;lt;` -> `&lt;`),
     * preserves supplementary Unicode code points above U+FFFF via `Character.toChars`,
     * and strips disallowed control characters (such as `&#0;`).
     */
    private fun decodeEntitiesOnce(input: String): String {
        return ENTITY_REGEX.replace(input) { match ->
            val token = match.groupValues[1]
            when {
                token.startsWith("#x", ignoreCase = true) -> {
                    decodeCodePoint(token.substring(2).toIntOrNull(16), match.value)
                }
                token.startsWith("#") -> {
                    decodeCodePoint(token.substring(1).toIntOrNull(10), match.value)
                }
                else -> NAMED_ENTITIES[token.lowercase()] ?: match.value
            }
        }
    }

    private fun decodeCodePoint(codePoint: Int?, original: String): String {
        if (codePoint == null || !Character.isValidCodePoint(codePoint)) return original
        // Strip NUL and control characters except tab and newline.
        val isDisallowedControl = (codePoint < 0x20 && codePoint != 0x09 && codePoint != 0x0A) ||
            codePoint in 0x7F..0x9F
        if (isDisallowedControl) return ""
        return String(Character.toChars(codePoint))
    }
}
