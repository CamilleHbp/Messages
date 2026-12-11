package com.anindra.messages.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DelayedSmsTest {
    @Test fun expiredAndRepeatedActionsOnlyMatchTheirOwnCountdown() {
        val message = DelayedSms("Hello", 2)
        assertTrue(message.isCurrent(message))
        assertFalse(message.isCurrent(null))
        assertFalse(message.isCurrent(DelayedSms("Hello", 2)))
    }
}
