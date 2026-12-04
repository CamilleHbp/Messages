package com.anindra.messages.data

enum class NotificationPreview {
    FULL, SENDER, HIDDEN;

    companion object {
        fun resolve(stored: String?, privacyMode: Boolean): NotificationPreview =
            if (privacyMode) HIDDEN else when (stored) {
                null, FULL.name -> FULL
                SENDER.name -> SENDER
                else -> HIDDEN
            }
    }
}
