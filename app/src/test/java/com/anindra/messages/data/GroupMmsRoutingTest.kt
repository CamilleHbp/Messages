package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class GroupMmsRoutingTest {
    private val groups = mapOf(1L to setOf("A"), 2L to setOf("A", "B"), 3L to setOf("A", "C"))

    @Test fun exactGroupWinsEvenWhenSenderHasAPrivateChat() {
        assertEquals(2L, GroupMmsRouting.match(groups, setOf("B", "A"), "B", false))
        assertNull(GroupMmsRouting.match(groups, setOf("A"), "A", true))
    }

    @Test fun undisclosedLocalNumberMustLeaveOnlyOnePossibleGroup() {
        assertEquals(2L, GroupMmsRouting.match(groups, setOf("A", "B", "me"), "A", true))
        assertNull(GroupMmsRouting.match(groups, setOf("A", "B", "C"), "A", true))
        assertNull(GroupMmsRouting.match(groups, setOf("A", "B", "D"), "A", false))
    }
}
