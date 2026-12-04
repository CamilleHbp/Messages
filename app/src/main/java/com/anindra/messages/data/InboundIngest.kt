package com.anindra.messages.data

/** How an inbound SMS is classified before it is stored. */
enum class InboundKind(val folderReason: String? = null) {
    NORMAL, BLOCKED_KEYWORD(TrashReason.BLOCKED_KEYWORD), BLOCKED_NUMBER, UNKNOWN_SENDER("unknown_sender")
}

/**
 * Storing a message that is itself blocked must not pull a trashed thread back
 * into the inbox. The message is already soft-deleted, so restoring the
 * conversation only resurrects a row the user emptied, and since the snippet
 * only ever picks up non-deleted messages it comes back looking blank.
 */
object InboundIngest {
    fun classify(senderBlocked: Boolean, caption: String, keywords: Set<String>,
                 isUnknown: () -> Boolean = { false }): InboundKind = when {
        senderBlocked -> InboundKind.BLOCKED_NUMBER
        KeywordFilter.isBlocked(caption, keywords) -> InboundKind.BLOCKED_KEYWORD
        isUnknown() -> InboundKind.UNKNOWN_SENDER
        else -> InboundKind.NORMAL
    }

    fun restoresTrashedConversation(kind: InboundKind): Boolean = kind == InboundKind.NORMAL
}
