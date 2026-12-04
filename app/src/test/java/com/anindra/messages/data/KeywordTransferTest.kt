package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class KeywordTransferTest {
    private fun read(text: String, json: Boolean = false) = KeywordTransfer.read(text.byteInputStream(), json)

    @Test fun mergesFossifyPhrasesWithoutReplacingExistingRules() {
        val imported = read("\uFEFF PRIZE,  café offer , , Prize , CAFÉ OFFER,another\n")
        assertEquals(linkedSetOf("Prize", "local", "café offer", "another"),
            KeywordTransfer.merge(linkedSetOf("Prize", "local"), imported))
        assertEquals(emptyList<String>(), read(" , \n ,"))
    }

    @Test fun plainExportIsDeterministicAndReadableByFossify() {
        assertEquals("claim now,win", KeywordTransfer.encode(setOf("win", "claim now"), false).toString(Charsets.UTF_8))
    }

    @Test fun keepsLiteralCommasWhenRoundTrippingPhrases() {
        val values = listOf("save, today", "\"bonus\"")
        assertTrue(KeywordTransfer.requiresJson(values))
        val output = KeywordTransfer.encode(values, true)
        assertEquals(values.sorted(), read(output.toString(Charsets.UTF_8), true))
        assertThrows(IllegalArgumentException::class.java) { KeywordTransfer.encode(values, false) }
    }

    @Test fun rejectsOversizedMalformedOrNonTextInputBeforeMerge() {
        assertThrows(Exception::class.java) { KeywordTransfer.read(byteArrayOf(0xc3.toByte(), 0x28).inputStream(), false) }
        assertThrows(Exception::class.java) { read("bad\u0000data") }
        assertThrows(Exception::class.java) { read("a".repeat(KeywordTransfer.MAX_BYTES + 1)) }
        assertThrows(Exception::class.java) { read("[\"one\",5]", true) }
        assertThrows(Exception::class.java) { read("[\"one\"] trailing", true) }
    }
}
