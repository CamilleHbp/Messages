package com.anindra.messages.data

data class Conversation(
    val id: Long,
    val address: String,
    val name: String,
    val snippet: String,
    val timestamp: Long,
    val unreadCount: Int,
    val isMe: Boolean,
    val archived: Boolean = false,
    val blocked: Boolean = false,
    val pinned: Boolean = false,
    val draft: String = "",
    val draftDate: Long = 0,
    val deletedAt: Long = 0,
    val display: String = address,
    val deletedReason: String = TrashReason.MANUAL,
    /** Set once a conversation has more than one recipient; blank otherwise. */
    val groupTitle: String = "",
    val recipientCount: Int = 1,
    val preferredReplySim: Int = -1,
    val groupMms: Boolean = false
)

data class Message(
    val id: Long,
    val conversationId: Long,
    val body: String,
    val timestamp: Long,
    val isMe: Boolean,
    val status: String,
    val mediaType: String = "text",
    val mediaUri: String = "",
    val reactions: Map<String, Int> = emptyMap(),
    val locked: Boolean = false,
    val subId: Int = -1,
    val transport: String = "sms",
    val deliveredAt: Long = 0,
    /** Who sent it. Blank means the conversation's own address. */
    val address: String = "",
    val recipientSends: List<RecipientSend> = emptyList(),
    val smsError: Int = 0,
    val mmsHttpStatus: Int = 0,
    val imagePartIds: List<Long> = emptyList(),
    val storedPhotoUris: List<String> = emptyList(),
    val richParts: List<RichPart> = emptyList(),
    val audioPartIds: List<Long> = emptyList()
) {
    val photoUris: List<String> get() = when {
        mediaType != "image" -> emptyList()
        storedPhotoUris.isNotEmpty() -> storedPhotoUris
        imagePartIds.isNotEmpty() -> imagePartIds.map { "content://mms/part/$it" }
        mediaUri.isNotBlank() -> listOf(mediaUri)
        else -> emptyList()
    }

    val audioUris: List<String> get() = richParts.filter { it.kind == RichPart.AUDIO }.map { it.uri }
        .ifEmpty { audioPartIds.map { "content://mms/part/$it" } }

    val canRetrySmallerPhotos: Boolean get() = isMe && status == "failed" && mediaType == "image" &&
        photoUris.isNotEmpty() && richParts.isEmpty() && smsError != MmsSupport.NO_ELIGIBLE_RECIPIENTS && smsError != MmsSupport.UNKNOWN_RECIPIENTS
    val outgoingMediaUris: List<String> get() = photoUris + richParts.filter { it.kind == RichPart.CARD || it.kind == RichPart.VIDEO }.map { it.uri }

    val hasGroupSendResults: Boolean get() = recipientSends.any { !it.direct }

    fun forRetry(chosenSim: Int?): Message = if (chosenSim == null) this else copy(subId = chosenSim)
}

data class BlockedNumber(
    val id: Long = 0,
    val number: String,
    val timestamp: Long = System.currentTimeMillis()
)

/** A keyword-blocked SMS parked in the "Spam & blocked" folder. */
data class BlockedMessage(
    val id: Long,
    val conversationId: Long,
    val address: String,
    val name: String,
    val body: String,
    val timestamp: Long,
    val blockedReason: String
)

/** A manually deleted message kept in Trash (message-level soft delete). */
data class TrashedMessage(
    val id: Long,
    val conversationId: Long,
    val address: String,
    val name: String,
    val body: String,
    val timestamp: Long,
    val deletedAt: Long
)

data class ScheduledMessage(
    val id: Long = 0,
    val address: String,
    val body: String,
    val timestamp: Long,
    val conversationId: Long,
    val subId: Int = -1,
    val photoCount: Int = 0,
    val editRevision: Long = 0
) : java.io.Serializable
