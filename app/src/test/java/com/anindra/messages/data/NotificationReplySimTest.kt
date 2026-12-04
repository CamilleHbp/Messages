package com.anindra.messages.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationReplySimTest {
    private val cards = SimCards.debugFake()

    @Test fun explicitChatChoicePrecedesReceivingLineAndGlobalChoice() {
        assertEquals(7, SimSelection.reply(7, 1, 1, cards))
        assertEquals(1, SimSelection.reply(-1, 1, 7, cards))
    }

    @Test fun removedSubscriptionsFallBackToAvailableCandidatesThenAndroid() {
        assertEquals(7, SimSelection.reply(4, 7, 1, cards))
        assertEquals(1, SimSelection.reply(4, 3, 1, cards))
        assertEquals(-1, SimSelection.reply(4, 3, 2, cards))
        assertEquals(-1, SimSelection.reply(1, 7, 1, emptyList()))
    }

    @Test fun missingPhonePermissionPreservesKnownSubscription() {
        assertEquals(7, SimSelection.reply(-1, 7, 1, null))
        assertEquals(1, SimSelection.reply(-1, -1, 1, null))
    }
}
