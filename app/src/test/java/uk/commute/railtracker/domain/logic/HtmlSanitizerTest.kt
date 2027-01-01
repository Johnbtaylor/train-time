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
}
