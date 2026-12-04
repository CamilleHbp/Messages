package com.anindra.messages.ui

import org.junit.Assert.*
import org.junit.Test

class ShorterSmsTest {
    @Test fun preservesGsmAccentsAndShowsTheExactOutgoingText() {
        val draft = "  J’ai rêvé à Noël. été über ç  "
        val result = shorterSms(draft, 3) { text ->
            assertEquals("J’ai revé à Noel. été über c", text)
            2
        }
        assertEquals(2, result?.parts)
    }

    @Test fun composedAndDecomposedLatinLettersGiveTheSameSuggestion() {
        assertEquals(ShorterSms("café foret", 1), shorterSms("cafe\u0301 fore\u0302t", 2) { 1 })
    }

    @Test fun preservesOtherScriptsEmojiAndExtendedCharacters() {
        assertEquals("the ☕ 漢 ड़", shorterSms("thê ☕ 漢 ड़", 3) { 2 }?.text)
        assertNull(shorterSms("Déjà", 2) { error("already GSM") })
    }

    @Test fun requiresRealSavingsAndAnAvailableSegmentCount() {
        assertNull(shorterSms("ê", 1) { error("single part") })
        assertNull(shorterSms("ê", 2) { 2 })
        assertNull(shorterSms("ê", 2) { 0 })
        assertNull(shorterSms("ê", 2) { throw SecurityException() })
    }
}
