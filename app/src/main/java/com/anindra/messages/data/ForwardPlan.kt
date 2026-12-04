package com.anindra.messages.data

/**
 * What a forward should hand to the SMS framework for a given source message.
 * Text stays an SMS; an image message is re-sent as MMS carrying its own
 * attachment, not as an SMS with an (often empty) caption.
 */
sealed interface ForwardPlan {

    data class Sms(val body: String) : ForwardPlan

    data class Mms(val mediaUri: String, val caption: String) : ForwardPlan

    companion object {
        fun forSelection(msg: Message, body: String, selectedPhoto: String? = null): List<ForwardPlan> {
            val photos = msg.photoUris
            if (selectedPhoto != null) {
                return if (selectedPhoto in photos) listOf(Mms(selectedPhoto, body)) else emptyList()
            }
            if (photos.isEmpty()) return listOf(Sms(body))
            return photos.mapIndexed { index, uri -> Mms(uri, if (index == 0) body else "") }
        }
    }
}
