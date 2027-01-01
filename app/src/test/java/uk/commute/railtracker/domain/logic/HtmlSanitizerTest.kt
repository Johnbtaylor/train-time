package uk.commute.railtracker.domain.logic

import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlSanitizerTest {

    @Test
    fun `strips tags and decodes HTML entities cleanly`() {
        val raw = """
            <p>Disruption between <b>Watford Junction</b> &amp; London Euston.<br/>
            More info at <a href="https://nationalrail.co.uk">National Rail&nbsp;Enquiries</a>.</p>
            <script>alert('xss')</script>
        """.trimIndent()

        val cleaned = HtmlSanitizer.stripHtml(raw)
        assertEquals(
            "Disruption between Watford Junction & London Euston.\nMore info at National Rail Enquiries.",
            cleaned,
        )
    }

    @Test
    fun `decodes entities in a single pass without double-decoding (L3)`() {
        assertEquals("&lt;b&gt;", HtmlSanitizer.stripHtml("&amp;lt;b&amp;gt;"))
        assertEquals("&#60;", HtmlSanitizer.stripHtml("&amp;#60;"))
        assertEquals("Use <Platform 2>", HtmlSanitizer.stripHtml("Use &lt;Platform 2&gt;"))
    }

    @Test
    fun `decodes supplementary code points above U+FFFF and strips NUL control chars (L3)`() {
        // U+1F683 (RAILWAY CAR) decimal 128643 / hex 1F683
        assertEquals("\uD83D\uDE83", HtmlSanitizer.stripHtml("&#128643;"))
        assertEquals("\uD83D\uDE83", HtmlSanitizer.stripHtml("&#x1F683;"))
        assertEquals("Train delayed", HtmlSanitizer.stripHtml("Train&#0; delayed&#7;"))
    }
}
