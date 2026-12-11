package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class OutgoingTextTest {
    private val draft = "  « J’ai rêvé à Noël… »\n\nété — ☕ 漢 ड़  "
    private val plain = "  \" J'ai rêvé à Noël... \"\n\nété - ☕ 漢 ड़  "
    private val folded = "  \" J'ai revé à Noel... \"\n\nété - ☕ 漢 ड़  "

    private fun prepare(enabled: Boolean, text: String = draft, count: (String) -> Int) =
        prepareOutgoingText(text, enabled, 1, false, false, count)

    @Test fun defaultCountsAndSendsExactlyWhatWasTyped() {
        assertEquals(OutgoingText(draft, 4, false), prepare(false) {
            assertEquals(draft, it)
            4
        })
    }

    @Test fun preservesAccentsWhenPunctuationAloneSavesAsManyParts() {
        assertEquals(OutgoingText(plain, 2, false), prepare(true) { if (it == draft) 3 else 2 })
    }

    @Test fun foldsOnlyUnsupportedLatinAccentsWhenItSavesAnotherPart() {
        assertEquals(OutgoingText(folded, 1, false), prepare(true) {
            when (it) { draft -> 3; plain -> 2; folded -> 1; else -> error(it) }
        })
    }

    @Test fun composedSpellingTakesPriorityAndTypographyAndParagraphsSurvive() {
        val typed = "l’e\u0301té\n\nà la plage"
        val expected = "l’été\n\nà la plage"
        assertEquals(expected, prepare(true, typed) { if (it == typed) 2 else 1 }.body)
    }

    @Test fun singlePartNoSavingsAndUnavailableCountsKeepOriginal() {
        assertEquals(draft, prepare(true) { assertEquals(draft, it); 1 }.body)
        assertEquals(draft, prepare(true) { 3 }.body)
        assertEquals(OutgoingText(draft, null, false), prepare(true) { throw SecurityException() })
        assertEquals(OutgoingText(draft, 3, false), prepare(true) { if (it == draft) 3 else 0 })
    }

    @Test fun mmsKeepsOriginalAndSmsUsesTheReducedCountForRouting() {
        assertEquals(OutgoingText(draft, null, true),
            prepareOutgoingText(draft, true, 2, true, false) { error("group MMS") })
        assertEquals(OutgoingText(draft, 2, true),
            prepareOutgoingText(draft, true, 1, false, true) { if (it == draft) 3 else 2 })
        assertEquals(OutgoingText(plain, 1, false),
            prepareOutgoingText(draft, true, 1, false, true) { if (it == draft) 2 else 1 })
    }
}
