package uk.commute.railtracker.domain.logic

/**
 * Safely strips HTML tags and decodes common HTML entities from NRCC disruption banners.
 * Pure Kotlin implementation so it works identically on Android runtime and JVM unit tests.
 */
object HtmlSanitizer {
    private val SCRIPT_OR_STYLE_REGEX = Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BLOCK_BREAK_REGEX = Regex("<\\s*(br|/p|/div|/li)\\s*/?>", RegexOption.IGNORE_CASE)
    private val TAG_REGEX = Regex("<[^>]+>")
    private val NUMERIC_ENTITY_REGEX = Regex("&#(\\d+);")
    private val HEX_ENTITY_REGEX = Regex("&#x([0-9a-fA-F]+);")
    private val MULTI_WHITESPACE_REGEX = Regex("[ \\t\\r]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{2,}")

    fun stripHtml(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var text = SCRIPT_OR_STYLE_REGEX.replace(raw, " ")
        text = BLOCK_BREAK_REGEX.replace(text, "\n")
        text = TAG_REGEX.replace(text, "")
        text = decodeEntities(text)
        text = MULTI_WHITESPACE_REGEX.replace(text, " ")
        text = text.lines().joinToString("\n") { it.trim() }
        text = MULTI_NEWLINE_REGEX.replace(text, "\n")
        return text.trim()
    }

    private fun decodeEntities(input: String): String {
        var result = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&ndash;", "–")
            .replace("&mdash;", "—")
            .replace("&pound;", "£")

        result = NUMERIC_ENTITY_REGEX.replace(result) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
        }
        result = HEX_ENTITY_REGEX.replace(result) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }
        return result
    }
}
