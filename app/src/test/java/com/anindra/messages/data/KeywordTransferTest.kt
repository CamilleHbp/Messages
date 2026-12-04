package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class KeywordTransferTest {
    private fun read(text: String, json: Boolean = false) = BlockedListFile.read(text.byteInputStream(), json)

    @Test fun mergesFossifyPhrasesWithoutReplacingExistingRules() {
        val imported = read("\uFEFF PRIZE,  café offer , , Prize , CAFÉ OFFER,another\n")
        assertEquals(linkedSetOf("Prize", "local", "café offer", "another"),
            BlockedListFile.mergeKeywords(linkedSetOf("Prize", "local"), imported))
        assertEquals(emptyList<String>(), read(" , \n ,"))
    }

    @Test fun plainExportIsDeterministicAndReadableByFossify() {
        assertEquals("claim now,win", BlockedListFile.encode(setOf("win", "claim now"), false).toString(Charsets.UTF_8))
    }

    @Test fun keepsLiteralCommasWhenRoundTrippingPhrases() {
        val values = listOf("save, today", "\"bonus\"")
        assertTrue(BlockedListFile.requiresJson(values))
        val output = BlockedListFile.encode(values, true)
        assertEquals(values.sorted(), read(output.toString(Charsets.UTF_8), true))
        assertThrows(IllegalArgumentException::class.java) { BlockedListFile.encode(values, false) }
    }

    @Test fun rejectsOversizedMalformedOrNonTextInputBeforeMerge() {
        assertThrows(Exception::class.java) { BlockedListFile.read(byteArrayOf(0xc3.toByte(), 0x28).inputStream(), false) }
        assertThrows(Exception::class.java) { read("bad\u0000data") }
        assertThrows(Exception::class.java) { read("a".repeat(BlockedListFile.MAX_BYTES + 1)) }
        assertThrows(Exception::class.java) { read("[\"one\",5]", true) }
        assertThrows(Exception::class.java) { read("[\"one\"] trailing", true) }
    }
}
