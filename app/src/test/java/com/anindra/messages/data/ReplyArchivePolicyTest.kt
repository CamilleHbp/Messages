package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class ReplyArchivePolicyTest {
    @Test fun onlyOrdinaryIncomingMessagesCanReturnAnArchivedChat() {
        for (kind in InboundKind.entries) {
            assertEquals(kind == InboundKind.NORMAL, ReplyArchivePolicy.canReturn(true, true, kind))
            assertFalse(ReplyArchivePolicy.canReturn(false, true, kind))
            assertFalse(ReplyArchivePolicy.canReturn(true, false, kind))
        }
    }

    @Test fun smsUsesMillisecondsAndMmsUsesProviderSecondPrecision() {
        assertEquals(1021L, ReplyArchivePolicy.arrivalCutoff(1021, false))
        assertEquals(1999L, ReplyArchivePolicy.arrivalCutoff(1000, true))
        assertEquals(999L, ReplyArchivePolicy.arrivalCutoff(0, true))
    }
}
