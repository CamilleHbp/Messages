package com.anindra.messages.ui

import com.anindra.messages.data.RecipientSend
import com.anindra.messages.data.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageDetailsTest {
    private fun msg(
        status: String = "sent",
        isMe: Boolean = true,
        transport: String = "sms",
        deliveredAt: Long = 0
    ) = Message(
        id = 1, conversationId = 1, body = "hi", timestamp = 1_700_000_000_000,
        isMe = isMe, status = status, transport = transport, deliveredAt = deliveredAt
    )

    @Test
    fun classifiesTransport() {
        assertEquals(MessageDetails.Kind.SMS, MessageDetails.kind("sms"))
        assertEquals(MessageDetails.Kind.MMS, MessageDetails.kind("mms"))
        assertEquals(MessageDetails.Kind.MMS, MessageDetails.kind("MMS"))
        assertEquals(MessageDetails.Kind.SMS, MessageDetails.kind(""))
        assertEquals("SMS", MessageDetails.kindLabel(MessageDetails.Kind.SMS))
        assertEquals("MMS", MessageDetails.kindLabel(MessageDetails.Kind.MMS))
    }

    @Test
    fun classifiesDirection() {
        assertEquals(MessageDetails.Direction.TO, MessageDetails.direction(isMe = true))
        assertEquals(MessageDetails.Direction.FROM, MessageDetails.direction(isMe = false))
    }

    @Test
    fun mapsEveryStatus() {
        assertEquals(MessageDetails.Status.SENDING, MessageDetails.status("sending"))
        assertEquals(MessageDetails.Status.SENT, MessageDetails.status("sent"))
        assertEquals(MessageDetails.Status.DELIVERED, MessageDetails.status("delivered"))
        assertEquals(MessageDetails.Status.RECEIVED, MessageDetails.status("received"))
        assertEquals(MessageDetails.Status.FAILED, MessageDetails.status("failed"))
        assertEquals(MessageDetails.Status.SENT, MessageDetails.status("unknown"))
    }

    @Test
    fun showsDeliveredTimeOnlyWhenActuallyDelivered() {
        assertEquals(1_700_000_000_500L, MessageDetails.deliveredAt(msg("delivered", deliveredAt = 1_700_000_000_500L)))
        assertNull(MessageDetails.deliveredAt(msg("delivered", deliveredAt = 0)))
        assertNull(MessageDetails.deliveredAt(msg("sent", deliveredAt = 1_700_000_000_500L)))
        assertNull(MessageDetails.deliveredAt(msg("received", deliveredAt = 1_700_000_000_500L, isMe = false)))
        assertNull(MessageDetails.deliveredAt(msg("failed", deliveredAt = 1_700_000_000_500L)))
    }

    @Test
    fun deliveryLabelRequiresEnabledReportsAndTheActualReceipt() {
        val tracked = RecipientSend("+15550000000", 1, parts = 2, sent = setOf(0, 1),
            direct = true, reportsRequested = true)
        val pending = msg().copy(recipientSends = listOf(tracked))
        assertEquals(MessageDetails.Status.AWAITING_REPORT, MessageDetails.bubbleStatus(pending, true))
        assertNull(MessageDetails.bubbleStatus(pending, false))
        val negative = pending.copy(recipientSends = listOf(tracked.copy(deliveryFailed = setOf(1))))
        assertEquals(MessageDetails.Status.UNDELIVERED, MessageDetails.status(negative))
        assertEquals(MessageDetails.Status.UNDELIVERED, MessageDetails.bubbleStatus(negative, true))
        assertEquals(MessageDetails.Status.DELIVERED, MessageDetails.bubbleStatus(msg("delivered"), true))
        assertNull(MessageDetails.bubbleStatus(msg("delivered"), false))
        assertNull(MessageDetails.bubbleStatus(msg(), true))
        assertNull(MessageDetails.bubbleStatus(pending.copy(recipientSends = listOf(tracked.copy(reportsRequested = false))), true))
        assertEquals(MessageDetails.Status.SENDING, MessageDetails.bubbleStatus(pending.copy(status = "sending"), true))
        assertEquals(MessageDetails.Status.FAILED, MessageDetails.status(negative.copy(status = "failed")))
    }
}
