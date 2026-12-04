package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class DirectSmsPartsTest {
    private val row = RecipientSend("555", 3, 3, direct = true, reportsRequested = true)

    @Test fun allPartsAreNeededAndCountsCannotChangeMidAttempt() {
        val two = row.result(3, 2, 3, false, true).result(3, 0, 3, false, true)
        assertEquals("sending", two.status)
        assertEquals(two, two.result(3, 1, 2, false, true))
        assertEquals(two, two.result(2, 1, 3, false, true))
        assertEquals(two, two.result(3, 3, 3, false, true))
        assertEquals("sent", two.result(3, 1, 3, false, true).status)
        assertEquals("failed", two.result(3, 1, 3, false, false).status)
    }

    @Test fun duplicateAndLateCallbacksCannotUndoAConfirmedPart() {
        val first = row.receipt(3, 1, 3, DeliveryReport.Delivered)
        assertEquals(first, first.result(3, 1, 3, false, false))
        assertEquals(first, first.receipt(3, 1, 3, DeliveryReport.Pending))
        assertEquals(first, first.receipt(3, 1, 3, DeliveryReport.Failed))
        val all = first.receipt(3, 2, 3, DeliveryReport.Delivered).receipt(3, 0, 3, DeliveryReport.Delivered)
        assertEquals("delivered", all.status)
        assertEquals(all, all.result(3, 0, 3, false, true))
    }

    @Test fun failedDeliveryIsTerminalForThatPartButSubmissionCannotBeRetried() {
        val waiting = row.receipt(3, 2, 3, DeliveryReport.Pending)
        assertFalse(waiting.failed)
        assertTrue(waiting.delivered.isEmpty())
        val result = waiting.receipt(3, 2, 3, DeliveryReport.Failed)
            .result(3, 1, 3, false, true).result(3, 0, 3, false, true)
        assertEquals(setOf(2), result.deliveryFailed)
        assertEquals("sent", result.status)
        assertFalse(result.failed)
        assertEquals(result, result.receipt(3, 2, 3, DeliveryReport.Delivered))
        assertEquals(result, result.receipt(2, 0, 3, DeliveryReport.Failed))
        val disabled = row.copy(reportsRequested = false)
        assertEquals(disabled, disabled.receipt(3, 0, 3, DeliveryReport.Delivered))
    }

    @Test fun gsmAndCdmaRequireAConfirmedDeliveryStatus() {
        assertEquals(DeliveryReport.Delivered, DeliveryReport.fromStatus("3gpp", 0))
        assertEquals(DeliveryReport.Pending, DeliveryReport.fromStatus("3gpp", 0x20))
        assertEquals(DeliveryReport.Failed, DeliveryReport.fromStatus("3gpp", 0x46))
        assertEquals(DeliveryReport.Failed, DeliveryReport.fromStatus("3gpp", 0x60))
        assertEquals(DeliveryReport.Delivered, DeliveryReport.fromStatus("3gpp2", 0x00020000))
        assertEquals(DeliveryReport.Pending, DeliveryReport.fromStatus("3gpp2", 0))
        assertEquals(DeliveryReport.Pending, DeliveryReport.fromStatus("3gpp2", 0x02010000))
        assertEquals(DeliveryReport.Failed, DeliveryReport.fromStatus("3gpp2", 0x03050000))
        assertNull(DeliveryReport.fromStatus("3gpp2", -1))
        assertNull(DeliveryReport.fromStatus("3gpp", 256))
        assertNull(DeliveryReport.fromStatus("other", 0))
    }
}
