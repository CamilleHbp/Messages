package com.anindra.messages.ui

import android.telephony.SmsManager
import com.anindra.messages.R
import com.anindra.messages.data.Message
import com.anindra.messages.data.MmsSupport
import org.junit.Assert.*
import org.junit.Test

class SendFailureRecoveryTest {
    private val photo = Message(1, 2, "caption", 0, true, "failed", mediaType = "image",
        storedPhotoUris = listOf("content://photo/1", "content://photo/2"), transport = "mms")

    @Test fun smallerCopiesAreOfferedOnlyForFailedOutgoingPhotoMessages() {
        assertTrue(photo.canRetrySmallerPhotos)
        assertFalse(photo.copy(isMe = false).canRetrySmallerPhotos)
        assertFalse(photo.copy(status = "sending").canRetrySmallerPhotos)
        assertFalse(photo.copy(mediaType = "text").canRetrySmallerPhotos)
        assertFalse(photo.copy(storedPhotoUris = emptyList()).canRetrySmallerPhotos)
        assertFalse(photo.copy(smsError = MmsSupport.NO_ELIGIBLE_RECIPIENTS).canRetrySmallerPhotos)
        val unknownRecipients = photo.copy(smsError = MmsSupport.UNKNOWN_RECIPIENTS)
        assertFalse(unknownRecipients.canRetrySmallerPhotos)
        assertEquals(R.string.mms_unknown_recipients, smsFailureLabel(unknownRecipients))
    }

    @Test fun smsResultCodesSelectTheirRecoveryAndDoNotCollideWithMmsCodes() {
        val cases = mapOf(
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED to R.string.sms_error_limit_exceeded,
            SmsManager.RESULT_RIL_REQUEST_RATE_LIMITED to R.string.sms_error_limit_exceeded,
            SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED to R.string.sms_error_short_code_not_allowed,
            SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE to R.string.sms_error_fixed_dialing,
            SmsManager.RESULT_RIL_ENCODING_ERR to R.string.sms_error_encoding,
            SmsManager.RESULT_NETWORK_REJECT to R.string.sms_error_network_rejected,
            SmsManager.RESULT_RIL_INVALID_SMSC_ADDRESS to R.string.sms_error_service_center,
            SmsManager.RESULT_RIL_SUBSCRIPTION_NOT_AVAILABLE to R.string.sms_error_sim_missing,
            SmsManager.RESULT_SMS_SEND_RETRY_FAILED to R.string.message_send_retry_later,
            999 to R.string.sms_unknown_recovery
        )
        cases.forEach { (code, resource) -> assertEquals(resource, smsFailureLabel(code)) }
        assertEquals(R.string.mms_failure_http, smsFailureLabel(photo.copy(smsError = SmsManager.MMS_ERROR_HTTP_FAILURE)))
    }
}
