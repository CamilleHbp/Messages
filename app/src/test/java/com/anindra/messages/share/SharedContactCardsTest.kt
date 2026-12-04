package com.anindra.messages.share

import com.anindra.messages.data.ContactCard
import org.junit.Assert.*
import org.junit.Test

class SharedContactCardsTest {
    @Test fun handsOffOnlyTheNamesAndNumbersShownInPreview() {
        val contacts = listOf(ContactCard("Chloé", listOf("+33123", "55512")), ContactCard("Émile", listOf("55513")))
        val source = contacts.joinToString("") { it.encode().replace("END:VCARD", "NOTE:personal note\r\nEMAIL:private@example.test\r\nEND:VCARD") }
        val shared = requireNotNull(SharedContactCards.outgoingText(source))
        assertEquals(contacts, ContactCard.parse(shared))
        assertFalse(shared.contains("NOTE"))
        assertFalse(shared.contains("EMAIL"))
    }

    @Test fun rejectsEmptyAndUnreadableCards() {
        assertNull(SharedContactCards.outgoingText("not a card"))
        assertNull(SharedContactCards.outgoingText("BEGIN:VCARD\r\nEND:VCARD"))
    }
}
