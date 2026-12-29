package com.anindra.messages.ui

import com.anindra.messages.data.Conversation
import org.junit.Assert.*
import org.junit.Test

class InboxKeyboardTest {
    @Test fun compactBubbleKeepsTheExactTotalForAccessibility() {
        assertEquals("1", bubbleCount(1))
        assertEquals("99", bubbleCount(99))
        assertEquals("99+", bubbleCount(100))
        assertEquals("99+", bubbleCount(Int.MAX_VALUE))
    }

    @Test fun followsEveryShrinkingFrameOnlyWhileParked() {
        assertTrue(shouldFollowResize(1200, 1100, true, false))
        assertTrue(shouldFollowResize(1100, 800, true, false))
        assertFalse(shouldFollowResize(800, 1200, true, false))
        assertFalse(shouldFollowResize(1200, 800, false, false))
        assertFalse(shouldFollowResize(1200, 800, true, true))
    }

    @Test fun hidesBubbleAsSoonAsFirstUnreadThreadIsVisibleBelowReadThreads() {
        val threads = listOf(0, 0, 4, 2).mapIndexed { i, count ->
            Conversation(i.toLong(), "", "", "", 0, count, false)
        }
        assertEquals(4, unreadBefore(threads, firstVisible = 3))
        assertEquals(0, unreadBefore(threads, firstVisible = 2))
        assertEquals(0, unreadBefore(threads, firstVisible = 1))
    }

    @Test fun countsMessagesOnlyInHiddenRowsEvenWhenTheListShrinks() {
        val threads = listOf(3, 0, 12).mapIndexed { i, count ->
            Conversation(i.toLong(), "", "", "", 0, count, false)
        }
        assertEquals(0, unreadBefore(threads, 0))
        assertEquals(3, unreadBefore(threads, 2))
        assertEquals(15, unreadBefore(threads, 5))
    }
}
