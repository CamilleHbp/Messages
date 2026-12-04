package com.anindra.messages.ui

import android.telephony.SmsManager
import com.anindra.messages.R
import com.anindra.messages.data.Message
import com.anindra.messages.data.MmsSupport
import com.anindra.messages.mms.SendRejection
import com.anindra.messages.sms.MmsSendFailure
import org.junit.Assert.*
import org.junit.Test

class MmsSendFailureTest {
    private val groupText = Message(1, 2, "Hello", 0, true, "failed", transport = "mms")

    @Test fun distinguishesCarrierConnectivityConfigurationSimAndData() {
        val expected = mapOf(
            SmsManager.MMS_ERROR_INVALID_APN to R.string.mms_failure_apn,
            SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS to R.string.mms_failure_connect,
            SmsManager.MMS_ERROR_DATA_DISABLED to R.string.mms_failure_data,
            SmsManager.MMS_ERROR_NO_DATA_NETWORK to R.string.mms_failure_network,
            SmsManager.MMS_ERROR_INACTIVE_SUBSCRIPTION to R.string.mms_failure_sim,
            SmsManager.MMS_ERROR_MMS_DISABLED_BY_CARRIER to R.string.mms_failure_carrier,
            SmsManager.MMS_ERROR_HTTP_FAILURE to R.string.mms_failure_http,
            SmsManager.MMS_ERROR_IO_ERROR to R.string.mms_failure_io,
            247 to R.string.chat_status_not_sent
        )
        for ((code, label) in expected) {
            assertEquals(label, smsFailureLabel(groupText.copy(smsError = code)))
            assertEquals(label, smsFailureLabel(groupText.copy(mediaType = "image", smsError = code)))
        }
    }

    @Test fun localRejectionsAndAndroidResultsStayDistinct() {
        assertEquals(MmsSupport.PHOTOS_TOO_LARGE, MmsSendFailure.localCode(SendRejection.TOO_LARGE, 2))
        assertEquals(R.string.mms_failure_size, smsFailureLabel(groupText.copy(
            smsError = MmsSendFailure.localCode(SendRejection.ATTACHMENT_TOO_LARGE, 1))))
        assertEquals(R.string.mms_no_eligible_recipients, smsFailureLabel(groupText.copy(
            smsError = MmsSendFailure.localCode(SendRejection.NO_RECIPIENTS, 0))))
        assertNull(MessageDetails.mmsFailureCodes(groupText.copy(smsError = MmsSendFailure.UNREADABLE)))
    }

    @Test fun detailsPreserveUnknownCodesAndOmitAbsentCodes() {
        val failed = groupText.copy(smsError = 247, mmsHttpStatus = 403)
        assertEquals("MMS 247 · HTTP 403", MessageDetails.mmsFailureCodes(failed))
        assertEquals("MMS 247", MessageDetails.mmsFailureCodes(failed.copy(mmsHttpStatus = 0)))
        assertNull(MessageDetails.mmsFailureCodes(failed.copy(status = "sent")))
        assertNull(MessageDetails.mmsFailureCodes(failed.copy(transport = "sms")))
    }
}
