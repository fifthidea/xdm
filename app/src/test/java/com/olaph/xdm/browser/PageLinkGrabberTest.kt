package com.olaph.xdm.browser

import com.olaph.xdm.engine.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLinkGrabberTest {
    @Test fun decodesJsStringAndFiltersBlockedAndNonHttpLinks() {
        val raw = "\"A\\thttps://cdn.example.com/file.zip\\tDownload ZIP\\n" +
            "I\\thttps://cdn.example.com/photo.jpg\\tHero photo\\n" +
            "M\\thttps://stream.example.com/video.mp4\\tClip\\n" +
            "A\\thttps://ads.tracker.example/ad.zip\\tAd\\n" +
            "A\\tjavascript:void(0)\\tBad\\n" +
            "A\\thttps://cdn.example.com/file.zip\\tDuplicate\""

        val parsed = PageLinkGrabber.parse(raw) { it.contains("ads.tracker.example") }
        assertEquals(3, parsed.size)
        assertEquals(FileCategory.ARCHIVES, parsed[0].category)
        assertTrue(parsed[0].isDownloadable)
        assertEquals(FileCategory.IMAGES, parsed[1].category)
        assertTrue(parsed[1].fromImageTag)
        assertEquals(FileCategory.VIDEO, parsed[2].category)

        assertEquals(2, PageLinkGrabber.filter(parsed, GrabbedKind.DOWNLOADABLE).size)
        assertEquals(1, PageLinkGrabber.filter(parsed, GrabbedKind.MEDIA).size)
        assertEquals(1, PageLinkGrabber.filter(parsed, GrabbedKind.IMAGES).size)
        assertEquals(3, PageLinkGrabber.filter(parsed, GrabbedKind.LINKS).size)
    }

    @Test fun handlesNullAndUnicodeEscapes() {
        assertEquals("", PageLinkGrabber.decodeJsString("null"))
        assertEquals("a&b", PageLinkGrabber.decodeJsString("\"a\\u0026b\""))
    }
}
