package com.anindra.messages.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Schedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeliveryIconTest {
    @Test fun clockSingleCheckAndDoubleCheckRepresentDistinctDeliveryStages() {
        assertEquals(Icons.Rounded.Schedule, deliveryIcon(MessageDetails.Status.SENDING))
        assertEquals(Icons.Rounded.Check, deliveryIcon(MessageDetails.Status.AWAITING_REPORT))
        assertEquals(Icons.Rounded.DoneAll, deliveryIcon(MessageDetails.Status.DELIVERED))
    }

    @Test fun missingReportsIncomingMessagesAndFailuresHaveNoSuccessIcon() {
        assertNull(deliveryIcon(null))
        for (status in listOf(MessageDetails.Status.SENT, MessageDetails.Status.RECEIVED,
            MessageDetails.Status.FAILED, MessageDetails.Status.UNDELIVERED)) {
            assertNull(deliveryIcon(status))
        }
    }
}
