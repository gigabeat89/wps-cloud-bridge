package th.gigabeat.wpscloudbridge.util

import org.junit.Assert.assertEquals
import org.junit.Test

class IncomingShareParserTest {

    @Test
    fun resolveFallbackName_preservesExistingExtension() {
        assertEquals(
            "Quarterly_Report.xlsx",
            IncomingShareParser.resolveFallbackName(
                rawPathSegment = "primary:Documents/Quarterly_Report.xlsx",
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                index = 1
            )
        )
    }

    @Test
    fun resolveFallbackName_appendsExtensionFromMimeWhenMissing() {
        assertEquals(
            "invoice_2026.pdf",
            IncomingShareParser.resolveFallbackName(
                rawPathSegment = "raw/invoice_2026",
                mimeType = "application/pdf",
                index = 1
            )
        )
    }

    @Test
    fun resolveFallbackName_generatesIndexedFallbackWhenSegmentBlank() {
        assertEquals(
            "shared_file_2.docx",
            IncomingShareParser.resolveFallbackName(
                rawPathSegment = null,
                mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                index = 2
            )
        )
        assertEquals(
            "shared_file_3",
            IncomingShareParser.resolveFallbackName(
                rawPathSegment = "",
                mimeType = "application/octet-stream",
                index = 3
            )
        )
    }
}
