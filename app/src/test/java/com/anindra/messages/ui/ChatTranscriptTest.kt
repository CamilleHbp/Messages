package com.anindra.messages.ui

import com.anindra.messages.data.Message
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatTranscriptTest {
    @Test fun ordersByTimeThenIdAndUsesOnlyVisibleContent() {
        fun message(id: Long, time: Long, body: String, me: Boolean = false) =
            Message(id, 4, body, time, me, "sent")
        val rows = listOf(message(3, 10, "private"), message(2, 10, "reply", true),
            message(1, 5, "earlier"), message(4, 12, ""))
        val text = ChatTranscript.format(rows, { if (it.isMe) "Me" else "Anna" }, Long::toString,
            { if (it.id == 3L) "@Lock" else it.body })
        assertEquals("[5] Anna: earlier\n\n[10] Me: reply\n\n[10] Anna: @Lock", text)
    }
}
