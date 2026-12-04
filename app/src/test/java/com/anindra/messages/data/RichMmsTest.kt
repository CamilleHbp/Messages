package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class RichMmsTest {
    @Test fun vcardRoundtripKeepsPunctuationUnicodeAndNumbers() {
        val card = ContactCard("Chloé, van; den\\ Berg", listOf("+33123456", "55512"))
        assertEquals(listOf(card), ContactCard.parse(card.encode()))
    }

    @Test fun foldedQuotedPrintableAndGroupedTelPropertiesAreReadable() {
        val raw = "BEGIN:VCARD\r\nVERSION:2.1\r\nFN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Chlo=C3=\r\n=A9\r\nitem1.TEL;TYPE=work:tel:+33123\r\nEND:VCARD\r\n"
        assertEquals(listOf(ContactCard("Chloé", listOf("+33123"))), ContactCard.parse(raw))
    }

    @Test fun presentationRetainsVideoAndCardsAlongsideExistingTypes() {
        val content = MmsSupport.content(listOf(MmsSupport.Part(2, "video/3gpp"),
            MmsSupport.Part(4, "TEXT/X-VCARD; CHARSET=utf-8"), MmsSupport.Part(5, "audio/amr"),
            MmsSupport.Part(6, "image/png"), MmsSupport.Part(7, "application/pdf")))
        assertEquals(listOf("video", "contact"), content.richParts.map { it.kind })
        assertEquals(listOf(5L), content.audioIds)
        assertEquals(listOf(6L), content.imageIds)
        assertEquals(1, content.omittedParts)
        assertEquals(content.richParts, RichPart.decode(RichPart.encode(content.richParts)))
    }

    @Test fun composerSendsTheContactVcardAlongsideTheAlbum() {
        val cardUri = "content://example/contact-1.vcf"
        assertEquals("text/x-vcard", MmsSupport.defaultAttachmentMime("application/octet-stream", cardUri))
        val row = Message(10, 4, "", 0, true, "sending", "image", "content://example/image",
            richParts = listOf(RichPart("contact", cardUri)))
        assertEquals(listOf("content://example/image", cardUri), row.outgoingMediaUris)
    }
}
