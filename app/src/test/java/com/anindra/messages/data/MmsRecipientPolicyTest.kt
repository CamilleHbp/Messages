package com.anindra.messages.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MmsRecipientPolicyTest {
    @Test fun alternateSpellingsOfBlockedMembersAreExcluded() {
        val members = listOf("+33612345678", "+33611223344", "06 11 22 33 44", "BANK")
        assertEquals(listOf("+33611223344"), MmsSupport.eligibleRecipients(members, listOf("06 12 34 56 78"), "FR"))
    }

    @Test fun emptyOrFullyBlockedMembershipHasNoFallback() {
        assertEquals(emptyList<String>(), MmsSupport.eligibleRecipients(emptyList(), emptyList(), "US"))
        assertEquals(emptyList<String>(), MmsSupport.eligibleRecipients(listOf("12345"), listOf("12345"), "US"))
    }
}
