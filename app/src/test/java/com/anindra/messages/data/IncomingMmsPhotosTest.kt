package com.anindra.messages.data

import org.junit.Assert.assertEquals
import org.junit.Test

class IncomingMmsPhotosTest {
    private val first = "content://mms/part/9"
    private val second = "content://mms/part/3"
    private val message = Message(8, 12, "Family", 100, false, "received", "image", first,
        transport = "mms", imagePartIds = listOf(9, 3))

    @Test fun preservesProviderSequenceAndCaptionWithoutCountingSupportedImagesAsOmitted() {
        val content = MmsSupport.content(listOf(MmsSupport.Part(9, "image/png"),
            MmsSupport.Part(8, "text/plain", "Family"), MmsSupport.Part(3, "image/jpeg")))
        assertEquals(listOf(9L, 3L), content.imageIds)
        assertEquals("Family", content.body)
        assertEquals(0, content.omittedParts)
        assertEquals(listOf(first, second), message.photoUris)
        assertEquals(listOf(first), message.copy(imagePartIds = emptyList()).photoUris)
    }

    @Test fun wholeMessageAndSelectedPhotoForwardExactlyTheIntendedPictures() {
        assertEquals(listOf(ForwardPlan.Mms(first, "Family"), ForwardPlan.Mms(second, "")),
            ForwardPlan.forSelection(message, message.body))
        assertEquals(listOf(ForwardPlan.Mms(second, "Family")),
            ForwardPlan.forSelection(message, message.body, second))
        assertEquals(emptyList<ForwardPlan>(), ForwardPlan.forSelection(message, message.body, "stale"))
    }
}
