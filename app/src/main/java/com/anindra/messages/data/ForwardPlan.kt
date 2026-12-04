package com.anindra.messages.data

/**
 * What a forward should hand to the SMS framework for a given source message.
 * Text stays an SMS; an image message is re-sent as MMS carrying its own
 * attachment, not as an SMS with an (often empty) caption.
 */
sealed interface ForwardPlan {

    data class Sms(val body: String) : ForwardPlan

    data class Mms(val mediaUris: List<String>, val caption: String, val richParts: List<RichPart> = emptyList()) : ForwardPlan

    companion object {
        fun forSelection(msg: Message, body: String, selectedPhoto: String? = null): List<ForwardPlan> {
            val photos = msg.photoUris
            if (selectedPhoto != null) {
                return if (selectedPhoto in photos) listOf(Mms(listOf(selectedPhoto), body)) else emptyList()
            }
            val media = msg.outgoingMediaUris
            if (media.isEmpty()) return listOf(Sms(body))
            return listOf(Mms(media, body, msg.richParts.filter { it.uri in media }))
        }
    }
}
