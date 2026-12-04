package com.anindra.messages

import com.anindra.messages.data.Conversation
import org.junit.Assert.*
import org.junit.Test

class ChatShortcutsTest {
    @Test fun excludesDeletedBlockedAndChangedRecipients() {
        val chat = Conversation(1, "123", "Anna", "", 0, 0, false)
        assertTrue(ChatShortcuts.eligible(chat, "123"))
        assertFalse(ChatShortcuts.eligible(null, "123"))
        assertFalse(ChatShortcuts.eligible(chat.copy(blocked = true), "123"))
        assertFalse(ChatShortcuts.eligible(chat.copy(deletedAt = 1), "123"))
        assertFalse(ChatShortcuts.eligible(chat, "456"))
    }
}
