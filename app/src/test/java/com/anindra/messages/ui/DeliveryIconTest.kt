package com.anindra.messages.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Schedule
import com.anindra.messages.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryIconTest {
    @Test fun outgoingProgressAndConfirmationExposeTheirOwnIconAndLabel() {
        assertEquals(Icons.Rounded.Schedule to R.string.message_status_sending, deliveryIcon(MessageDetails.Meta.SENDING, true))
        assertEquals(Icons.Rounded.DoneAll to R.string.status_delivered, deliveryIcon(MessageDetails.Meta.DELIVERED, true))
        assertNull(deliveryIcon(MessageDetails.Meta.KIND, true))
    }

    @Test fun incomingMessagesHaveNoDeliveryIcon() {
        MessageDetails.Meta.entries.forEach { assertNull(deliveryIcon(it, false)) }
    }
}
