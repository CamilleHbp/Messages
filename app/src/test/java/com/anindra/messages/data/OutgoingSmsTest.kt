package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class OutgoingSmsTest {
    private val draft = "  « J’ai rêvé à Noël… »\n\nété — ☕ 漢 ड़  "
    private val plain = "  \" J'ai rêvé à Noël... \"\n\nété - ☕ 漢 ड़  "
    private val folded = "  \" J'ai revé à Noel... \"\n\nété - ☕ 漢 ड़  "

    private fun prepare(enabled: Boolean, text: String = draft, count: (String) -> Int) =
        prepareSms(text, enabled, count)

    @Test fun defaultCountsAndSendsExactlyWhatWasTyped() {
        assertEquals(OutgoingSms(draft, 4), prepare(false) {
            assertEquals(draft, it)
            4
        })
    }

    @Test fun preservesAccentsWhenPunctuationAloneSavesAsManyParts() {
        assertEquals(OutgoingSms(plain, 2), prepare(true) { if (it == draft) 3 else 2 })
    }

    @Test fun foldsOnlyUnsupportedLatinAccentsWhenItSavesAnotherPart() {
        assertEquals(OutgoingSms(folded, 1), prepare(true) {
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
        assertEquals(OutgoingSms(draft, null), prepare(true) { throw SecurityException() })
        assertEquals(OutgoingSms(draft, 3), prepare(true) { if (it == draft) 3 else 0 })
    }

}
