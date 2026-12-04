package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class ScreenUnknownSenderTest {
    @Test fun checksContactsOnlyAfterExplicitRules() {
        assertEquals(InboundKind.BLOCKED_NUMBER, InboundIngest.classify(true, "offer", setOf("offer")) { error("lookup") })
        assertEquals(InboundKind.BLOCKED_KEYWORD, InboundIngest.classify(false, "offer", setOf("offer")) { error("lookup") })
    }

    @Test fun onlyConfirmedUnknownSendersGoToTheRecoverableFolder() {
        val unknown = InboundIngest.classify(false, "code", emptySet()) { true }
        assertEquals("unknown_sender", unknown.folderReason)
        assertFalse(InboundIngest.restoresTrashedConversation(unknown))
        assertNull(InboundIngest.classify(false, "code", emptySet()) { false }.folderReason)
        assertEquals(InboundKind.NORMAL, InboundIngest.classify(false, "code", emptySet()))
        assertFalse(RetentionPolicy.KEYWORD_BLOCKED_SQL.contains("unknown_sender"))
    }
}
