package com.anindra.messages.ui

import android.telephony.SmsManager
import com.anindra.messages.R
import com.anindra.messages.data.Message
import com.anindra.messages.data.MmsSupport
import com.anindra.messages.sms.MmsSendFailure

internal fun smsFailureLabel(message: Message): Int {
    if (message.transport == MmsSupport.TRANSPORT_MMS || message.mediaType != "text") {
        return when (message.smsError) {
            MmsSupport.PHOTOS_TOO_LARGE -> R.string.photos_exceed_mms_limit
            MmsSupport.UNKNOWN_RECIPIENTS -> R.string.mms_unknown_recipients
            MmsSupport.NO_ELIGIBLE_RECIPIENTS -> R.string.mms_no_eligible_recipients
            MmsSendFailure.TOO_LARGE -> R.string.mms_failure_size
            MmsSendFailure.GROUP_UNSUPPORTED -> R.string.mms_failure_group
            MmsSendFailure.UNREADABLE, SmsManager.MMS_ERROR_IO_ERROR -> R.string.mms_failure_io
            MmsSendFailure.NO_TRANSPORT, SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> R.string.mms_failure_config
            SmsManager.MMS_ERROR_INVALID_APN -> R.string.mms_failure_apn
            SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> R.string.mms_failure_connect
            SmsManager.MMS_ERROR_HTTP_FAILURE -> R.string.mms_failure_http
            SmsManager.MMS_ERROR_NO_DATA_NETWORK -> R.string.mms_failure_network
            SmsManager.MMS_ERROR_INACTIVE_SUBSCRIPTION, SmsManager.MMS_ERROR_INVALID_SUBSCRIPTION_ID -> R.string.mms_failure_sim
            SmsManager.MMS_ERROR_DATA_DISABLED -> R.string.mms_failure_data
            SmsManager.MMS_ERROR_MMS_DISABLED_BY_CARRIER -> R.string.mms_failure_carrier
            SmsManager.MMS_ERROR_RETRY -> R.string.mms_failure_retry
            else -> R.string.chat_status_not_sent
        }
    }
    return smsFailureLabel(message.smsError)
}

internal fun smsFailureLabel(code: Int): Int =
    when (code) {
        SmsManager.RESULT_ERROR_RADIO_OFF -> R.string.sms_radio_recovery
        SmsManager.RESULT_ERROR_NO_SERVICE, SmsManager.RESULT_RADIO_NOT_AVAILABLE,
        SmsManager.RESULT_RIL_RADIO_NOT_AVAILABLE, SmsManager.RESULT_RIL_NO_NETWORK_FOUND,
        SmsManager.RESULT_RIL_NETWORK_NOT_READY -> R.string.sms_service_recovery
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED, SmsManager.RESULT_RIL_REQUEST_RATE_LIMITED -> R.string.sms_error_limit_exceeded
        SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE -> R.string.sms_error_fixed_dialing
        SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED, SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> R.string.sms_error_short_code_not_allowed
        SmsManager.RESULT_ERROR_NULL_PDU, SmsManager.RESULT_ENCODING_ERROR, SmsManager.RESULT_RIL_ENCODING_ERR,
        SmsManager.RESULT_INVALID_SMS_FORMAT, SmsManager.RESULT_RIL_INVALID_SMS_FORMAT -> R.string.sms_error_encoding
        SmsManager.RESULT_NETWORK_REJECT, SmsManager.RESULT_RIL_NETWORK_REJECT,
        SmsManager.RESULT_RIL_ACCESS_BARRED -> R.string.sms_error_network_rejected
        SmsManager.RESULT_INVALID_SMSC_ADDRESS, SmsManager.RESULT_RIL_INVALID_SMSC_ADDRESS -> R.string.sms_error_service_center
        SmsManager.RESULT_RIL_SIM_ABSENT, SmsManager.RESULT_RIL_NO_SUBSCRIPTION,
        SmsManager.RESULT_RIL_SUBSCRIPTION_NOT_AVAILABLE -> R.string.sms_error_sim_missing
        SmsManager.RESULT_NO_RESOURCES, SmsManager.RESULT_RIL_NO_RESOURCES,
        SmsManager.RESULT_SMS_SEND_RETRY_FAILED, SmsManager.RESULT_RIL_SMS_SEND_FAIL_RETRY -> R.string.message_send_retry_later
        else -> R.string.sms_unknown_recovery
    }
