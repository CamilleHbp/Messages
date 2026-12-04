package com.anindra.messages.sms

import com.anindra.messages.data.MmsSupport
import com.anindra.messages.mms.SendRejection

internal object MmsSendFailure {
    const val UNREADABLE = -3
    const val TOO_LARGE = -4
    const val NO_TRANSPORT = -5
    const val GROUP_UNSUPPORTED = -6

    fun localCode(reason: SendRejection, attachments: Int): Int = when (reason) {
        SendRejection.NO_RECIPIENTS -> MmsSupport.NO_ELIGIBLE_RECIPIENTS
        SendRejection.TOO_LARGE, SendRejection.ATTACHMENT_TOO_LARGE ->
            if (attachments > 1) MmsSupport.PHOTOS_TOO_LARGE else TOO_LARGE
        SendRejection.ATTACHMENT_UNREADABLE -> UNREADABLE
        SendRejection.NO_TRANSPORT -> NO_TRANSPORT
        SendRejection.GROUP_MMS_UNSUPPORTED -> GROUP_UNSUPPORTED
        else -> 0
    }
}
