package com.anindra.messages.sms

import org.junit.Assert.*
import org.junit.Test

class ChatNotificationChannelTest {
    @Test fun channelIdsRemainDistinctAcrossTheFullConversationIdRange() {
        val privateChat = ChatNotificationChannel.id(1)
        val group = ChatNotificationChannel.id(1L + (1L shl 32))
        assertNotEquals(privateChat, group)
        assertEquals(privateChat, ChatNotificationChannel.id(1))
        assertNotEquals("messages_default", privateChat)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingConversationIds() {
        ChatNotificationChannel.id(0)
    }
}
