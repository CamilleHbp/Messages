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
    return when (message.smsError) {
        SmsManager.RESULT_ERROR_RADIO_OFF -> R.string.sms_radio_recovery
        SmsManager.RESULT_ERROR_NO_SERVICE, SmsManager.RESULT_RADIO_NOT_AVAILABLE,
        SmsManager.RESULT_RIL_RADIO_NOT_AVAILABLE, SmsManager.RESULT_RIL_NETWORK_NOT_READY -> R.string.sms_service_recovery
        else -> R.string.sms_unknown_recovery
    }
}
