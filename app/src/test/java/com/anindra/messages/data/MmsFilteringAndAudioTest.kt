package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class MmsFilteringAndAudioTest {
    @Test fun filtersCaptionAndSenderBeforeSynthesizedAttachmentDescriptions() {
        val content = MmsSupport.content(listOf(MmsSupport.Part(2, "application/octet-stream")))
        assertEquals(InboundKind.NORMAL, InboundIngest.classify(false, content.caption, setOf("attachment")))
        assertEquals(InboundKind.BLOCKED_NUMBER, InboundIngest.classify(true, "", emptySet()))
        assertEquals(InboundKind.BLOCKED_KEYWORD, InboundIngest.classify(false, "Limited OFFER", setOf("offer")))
    }

    @Test fun preservesAudioOrderAlongsidePicturesAndCaption() {
        val content = MmsSupport.content(listOf(MmsSupport.Part(7, "audio/amr"), MmsSupport.Part(8, "image/png"),
            MmsSupport.Part(9, "Audio/WAV; codec=pcm"), MmsSupport.Part(10, "text/plain", "Hello")))
        assertEquals(listOf(7L, 9L), content.audioIds)
        assertEquals(listOf(8L), content.imageIds)
        assertEquals("Hello", content.body)
        assertEquals(0, content.omittedParts)
    }
}
