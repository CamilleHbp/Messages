package com.anindra.messages.ui

import com.anindra.messages.R
import com.anindra.messages.data.RecipientSend
import com.anindra.messages.data.Message

/** Pure derivation of the "Message details" rows, kept out of the composable so
 *  the classification is unit tested. Localization happens in the UI. */
object MessageDetails {
    enum class Kind { SMS, MMS }
    enum class Direction { TO, FROM }
    enum class Status { SENDING, SENT, AWAITING_REPORT, UNDELIVERED, DELIVERED, RECEIVED, FAILED }

    fun kind(transport: String): Kind =
        if (transport.equals("mms", ignoreCase = true)) Kind.MMS else Kind.SMS

    fun direction(isMe: Boolean): Direction = if (isMe) Direction.TO else Direction.FROM

    fun status(status: String): Status = when (status) {
        "sending" -> Status.SENDING
        "delivered" -> Status.DELIVERED
        "received" -> Status.RECEIVED
        "failed" -> Status.FAILED
        else -> Status.SENT
    }

    fun status(raw: String, receipt: RecipientSend?): Status {
        val base = status(raw)
        if (base != Status.SENT || receipt == null) return base
        return when {
            receipt.deliveryFailed.isNotEmpty() -> Status.UNDELIVERED
            receipt.reportsRequested == true && receipt.sent.isNotEmpty() && receipt.delivered.size < receipt.parts ->
                Status.AWAITING_REPORT
            else -> base
        }
    }

    fun status(message: Message): Status =
        status(message.status, message.recipientSends.singleOrNull()?.takeIf { it.direct })

    fun label(status: Status): Int = when (status) {
        Status.SENDING -> R.string.message_status_sending
        Status.SENT -> R.string.message_status_sent
        Status.AWAITING_REPORT -> R.string.message_awaiting_delivery
        Status.UNDELIVERED -> R.string.notif_not_delivered
        Status.DELIVERED -> R.string.message_status_delivered
        Status.RECEIVED -> R.string.message_status_received
        Status.FAILED -> R.string.message_status_failed
    }

    fun mmsFailureCodes(message: Message): String? {
        if (kind(message.transport) != Kind.MMS || message.status != "failed") return null
        return listOfNotNull(
            message.smsError.takeIf { it > 0 }?.let { "MMS $it" },
            message.mmsHttpStatus.takeIf { it > 0 }?.let { "HTTP $it" }
        ).joinToString(" · ").ifEmpty { null }
    }

    fun bubbleStatus(message: Message, deliveryReports: Boolean): Status? {
        if (!message.isMe) return null
        return when (val state = status(message)) {
            Status.SENDING -> state
            Status.DELIVERED, Status.AWAITING_REPORT, Status.UNDELIVERED -> state.takeIf { deliveryReports }
            else -> null
        }
    }

    /** Epoch millis of the delivery confirmation, or null when the message was
     *  never delivered (incoming, still sending, failed, or no report). */
    fun deliveredAt(message: Message): Long? =
        message.deliveredAt.takeIf { status(message.status) == Status.DELIVERED && it > 0 }

    fun kindLabel(kind: Kind): String = if (kind == Kind.MMS) "MMS" else "SMS"
}
