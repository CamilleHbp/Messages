package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class TextMmsPolicyTest {
    @Test fun directMessagesUseSelectedSimSegmentCountOnlyWhenEnabled() {
        assertFalse(TextMmsPolicy.useMms(1, false, false) { error("unexpected lookup") })
        assertFalse(TextMmsPolicy.useMms(1, false, true) { 1 })
        assertTrue(TextMmsPolicy.useMms(1, false, true) { 2 })
        assertFalse(TextMmsPolicy.useMms(1, false, true) { throw SecurityException() })
    }

    @Test fun separateGroupDeliveryNeverExposesMembershipBecauseOfTextLength() {
        assertFalse(TextMmsPolicy.useMms(3, false, true) { error("unexpected lookup") })
        assertTrue(TextMmsPolicy.useMms(3, true, false) { error("unexpected lookup") })
    }
}
