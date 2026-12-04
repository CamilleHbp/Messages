package com.anindra.messages.data

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class OutgoingVideoTest {
    @Test fun captionAndAllPartsConsumeTheCarriersVideoBudget() {
        val cap = 300_000
        val plain = OutgoingVideo.budget(cap, "", 1)
        assertTrue(plain in 1 until cap.toLong())
        assertEquals(plain - 512 - 4, OutgoingVideo.budget(cap, "🎞", 1))
        assertEquals(plain - 512, OutgoingVideo.budget(cap, "", 2))
        assertEquals(0, OutgoingVideo.budget(1, "", 1))
    }

    @Test fun sourceWithUnknownLengthIsBoundedAndExactLimitIsAccepted() {
        val clip = ByteArray(9_000) { it.toByte() }
        val exact = ByteArrayOutputStream()
        assertEquals(9_000L, OutgoingVideo.copyBounded(clip.inputStream(), exact, 9_000))
        assertArrayEquals(clip, exact.toByteArray())
        val smaller = ByteArrayOutputStream()
        assertTrue(OutgoingVideo.copyBounded(clip.inputStream(), smaller, 8_500) > 8_500)
        assertTrue(smaller.size() <= 8_500)
    }

    @Test fun videosAndCardsRemainInRetryAlongsidePhotos() {
        val video = "content://com.anindra.messages.fileprovider/composer-media/mms-video-123.mp4"
        val card = RichPart(RichPart.CARD, "content://mms/part/2")
        val media = Message(10, 4, "", 0, true, "failed", "image",
            storedPhotoUris = listOf("content://mms/part/1"), richParts = listOf(RichPart(RichPart.VIDEO, video), card))
        assertEquals(listOf("content://mms/part/1", video, card.uri), media.outgoingMediaUris)
        val forward = ForwardPlan.forSelection(media, "a caption").single() as ForwardPlan.Mms
        assertEquals(media.outgoingMediaUris, forward.mediaUris)
        assertEquals(media.richParts, forward.richParts)
        assertFalse(media.canRetrySmallerPhotos)
        assertTrue(OutgoingVideo.isComposerVideo(video))
        assertFalse(OutgoingVideo.isComposerVideo("content://example.org/mms-video-123.jpg"))
    }
}
