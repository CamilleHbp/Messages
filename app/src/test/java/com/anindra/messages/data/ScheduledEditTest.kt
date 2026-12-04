package com.anindra.messages.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduledEditTest {
    private val now = 100L
    private val row = ScheduledMessage(42, "5551234", "old", 125, 3, 7, 3)

    @Test fun permitsTextOnlyPhotoOnlyAndOrderedReplacements() {
        assertTrue(ScheduledEdit("new", 101, emptyList()).validFor(row, now))
        assertTrue(ScheduledEdit("", 200, listOf("2", "content://picker/photo", "0")).validFor(row, now))
        assertTrue(ScheduledEdit("a".repeat(1600), 101, emptyList()).validFor(row, now))
    }

    @Test fun rejectsEmptyExpiredOrOverlongEdits() {
        assertFalse(ScheduledEdit(" ", 101, emptyList()).validFor(row, now))
        assertFalse(ScheduledEdit("old", now, listOf("0")).validFor(row, now))
        assertFalse(ScheduledEdit("a".repeat(1601), 200, listOf("0")).validFor(row, now))
    }

    @Test fun rejectsMissingDuplicateOrMalformedOriginalSlots() {
        for (invalid in listOf(listOf("0", "0"), listOf("-1"), listOf("3"), listOf("01"), listOf("file:///bad"))) {
            assertFalse(invalid.toString(), ScheduledEdit("", 200, invalid).validFor(row, now))
        }
    }
}
