package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class BlockedNumberTransferTest {
    @Test fun mergesFormattedNumbersAndKeepsShortCodesAndNamedSendersDistinct() {
        val values = BlockedNumberTransfer.read("\uFEFF+33 6 12 34 56 78,114,114\r\nCity123, CITY123, Club123".byteInputStream(), false)
        val added = BlockedNumberTransfer.additions(listOf("06.12.34.56.78", "112"), values, "FR")
        assertEquals(listOf("114", "City123", "Club123"), added)
        assertTrue(BlockedNumberTransfer.additions(added, added, "FR").isEmpty())
        assertEquals(listOf("+33612345678"), BlockedNumberTransfer.exportEntries(listOf("06.12.34.56.78", "+33612345678"), "FR"))
    }

    @Test fun preservesInternationalPrefixesAndNationalNumbersWithDifferentCountryCodes() {
        val values = listOf("+1 (415) 555-0123", "+44 7415 550123", "415-555-0123")
        assertEquals(listOf("+14155550123", "+447415550123"), BlockedNumberTransfer.additions(emptyList(), values, "US"))
    }

    @Test fun rejectsMalformedDocumentsBeforeTheMerge() {
        for (invalid in listOf("", " , ", "112,++3345", "112,12+45", "112,@@", "name".repeat(90), "abc\tdef")) {
            assertThrows(Exception::class.java) { BlockedNumberTransfer.read(invalid.byteInputStream(), false) }
        }
        assertThrows(Exception::class.java) { BlockedNumberTransfer.read("[123]".byteInputStream(), true) }
    }

    @Test fun preservesCommasInExistingAlphanumericSenderIds() {
        val values = listOf("ACME,INC", "+33123456789")
        assertTrue(BlockedListFile.requiresJson(values))
        val encoded = BlockedListFile.encode(values, true)
        assertEquals(values.sorted(), BlockedNumberTransfer.read(encoded.inputStream(), true))
    }
}
