package com.anindra.messages.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PortableRichBackupTest {
    private val msg = Message(1, 1, "", 1, false, "received", mediaType = "audio", audioPartIds = listOf(4, 9))

    @Test fun providerAudioUsesPartOrder() {
        assertEquals(listOf("content://mms/part/4", "content://mms/part/9"), msg.audioUris)
    }

    @Test fun restoredAudioUsesOnlyItsLocalFilesAndKeepsOrder() {
        val audio = listOf("content://files/second.amr", "content://files/first.amr")
        val parts = listOf(RichPart(RichPart.VIDEO, "content://files/a.mp4")) + audio.map { RichPart(RichPart.AUDIO, it) }
        assertEquals(audio, msg.copy(richParts = RichPart.decode(RichPart.encode(parts))).audioUris)
    }

    @Test fun inlineCardUsesTheSameTextForDisplayAndBackup() {
        val name = "Zoé"
        assertEquals(name, ContactCard.inlineText(name))
        assertEquals(name, ContactCard.inlineText(name.toByteArray().toString(Charsets.ISO_8859_1)))
        assertEquals("美", ContactCard.inlineText("美"))
    }
}
