package com.anindra.messages.ui

import org.junit.Assert.*
import org.junit.Test

class SmsSegmentsTest {
    @Test fun hidesCountsForAttachmentsBlankAndSingleSegments() {
        assertNull(multipartCount("caption", true) { error("must skip MMS") })
        assertNull(multipartCount("  ", false) { error("must skip empty SMS") })
        assertNull(multipartCount("text", false) { 1 })
    }

    @Test fun showsPlatformCountForTheTextThatWillBeSent() {
        assertEquals(3, multipartCount("  🎉message  ", false) {
            assertEquals("🎉message", it)
            3
        })
        assertNull(multipartCount("text", false) { throw SecurityException() })
    }
}
