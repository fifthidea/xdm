package com.olaph.xdm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchUrlExtractorTest {
    @Test fun extractsDeduplicatesAndClassifiesUrlsFromMessyText() {
        val raw = """
            Check out https://cdn.example.com/archive.zip, and mirror:
            https://cdn.example.com/archive.zip.
            Stream: https://edge.example.com/video/master.m3u8?token=abc)
            YT video: https://youtu.be/aqz-KE-bpKQ!
            YT playlist: https://www.youtube.com/playlist?list=PL1234567890
            Not a url: ftp://old.example.com/file.bin javascript:alert(1)
        """.trimIndent()

        val items = BatchUrlExtractor.extract(raw)
        assertEquals(4, items.size)
        assertEquals("https://cdn.example.com/archive.zip", items[0].url)
        assertEquals(BatchUrlKind.HTTP, items[0].kind)
        assertEquals("archive.zip", items[0].suggestedName)

        assertEquals("https://edge.example.com/video/master.m3u8?token=abc", items[1].url)
        assertEquals(BatchUrlKind.HLS, items[1].kind)

        assertEquals("https://youtu.be/aqz-KE-bpKQ", items[2].url)
        assertEquals(BatchUrlKind.YOUTUBE_VIDEO, items[2].kind)

        assertEquals(BatchUrlKind.YOUTUBE_PLAYLIST, items[3].kind)
    }

    @Test fun respectsLimitAndHandlesBlankInput() {
        assertTrue(BatchUrlExtractor.extract("").isEmpty())
        assertTrue(BatchUrlExtractor.extract(null).isEmpty())
        val many = (1..20).joinToString("\n") { "https://files.example.com/file$it.bin" }
        assertEquals(5, BatchUrlExtractor.extract(many, limit = 5).size)
    }

    @Test fun parsesCustomHeadersAndRejectsMalformedOrControlChars() {
        val raw = """
            # comment line
            Referer: https://example.com/page
            Authorization: Bearer secret-token-123
            Bad Name: value
            EmptyVal:
            :no-name
            X-Good_Header: a=1; b=2
        """.trimIndent()
        val parsed = BatchUrlExtractor.parseHeaders(raw)
        assertEquals(
            mapOf(
                "Referer" to "https://example.com/page",
                "Authorization" to "Bearer secret-token-123",
                "X-Good_Header" to "a=1; b=2",
            ),
            parsed,
        )
    }
}
