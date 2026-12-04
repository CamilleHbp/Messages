package com.anindra.messages.data

import android.telephony.SmsManager
import com.anindra.messages.mms.pdu.PduParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class IncomingMmsRecoveryTest {
    private fun status(code: Int) = PduParser(byteArrayOf(0x8c.toByte(), 0x84.toByte(), 0x8d.toByte(),
        0x92.toByte(), 0x99.toByte(), code.toByte())).parse()

    @Test fun headerOnlyRetrieveStatusesAreClassifiedWithoutGuessingFromLength() {
        for (code in listOf(0xc0, 0xc1, 0xc2, 0xdf, 0x81)) {
            val parsed = status(code)
            assertNotNull(parsed)
            assertEquals(MmsRetry.AUTO_RETRY, MmsRetry.retrieveOutcome(parsed))
        }
        for (code in listOf(0xe0, 0xe2, 0xe3)) {
            assertEquals(MmsRetry.NO_RETRY, MmsRetry.retrieveOutcome(status(code)))
        }
    }

    @Test fun incompleteSuccessAndUnreadableBodiesStayEligible() {
        assertEquals(MmsRetry.AUTO_RETRY, MmsRetry.retrieveOutcome(status(0x80)))
        for (size in listOf(0, 4, 511, 512, 2048)) {
            assertEquals(MmsRetry.AUTO_RETRY, MmsRetry.retrieveOutcome(PduParser(ByteArray(size)).parse()))
        }
    }

    @Test fun missingDataNetworkCanRecoverButAnExpiredDownloadCannot() {
        assertEquals(MmsRetry.AUTO_RETRY, MmsRetry.classify(SmsManager.MMS_ERROR_NO_DATA_NETWORK))
        assertEquals(MmsRetry.NO_RETRY, MmsRetry.classify(SmsManager.MMS_ERROR_HTTP_FAILURE, 410))
    }
}
