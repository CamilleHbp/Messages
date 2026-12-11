package com.anindra.messages.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendNowTest {
    private val queued = ComposerRecord("Message", emptyList(), 2, ComposerState.QUEUED, 5000)

    @Test fun onlyTheDisplayedQueuedMessageCanBeSentImmediately() {
        assertTrue(queued.isCurrentQueuedSend(queued.copy()))
        assertFalse(queued.isCurrentQueuedSend(null))
        assertFalse(queued.isCurrentQueuedSend(queued.copy(deadline = 7000)))
        assertFalse(queued.isCurrentQueuedSend(queued.copy(simId = 1)))
        for (state in listOf(ComposerState.DRAFT, ComposerState.REVIEW)) {
            val changed = queued.copy(state = state)
            assertFalse(queued.isCurrentQueuedSend(changed))
            assertFalse(changed.isCurrentQueuedSend(changed))
        }
    }
}
