package com.anindra.messages.data

import org.junit.Assert.*
import org.junit.Test

class PortablePhotosTest {
    @Test fun smsIeKeepsEveryPhotoInPresentationOrder() {
        val message = SmsIeBackup.parse("""[{"m_type":132,"address":"555","__parts":[
            {"ct":"image/png","_data":"two","seq":2},{"ct":"text/plain","text":"caption"},
            {"ct":"image/jpeg","_data":"one","seq":1}]}]""") { it.toByteArray() }.messages.single()
        assertEquals("caption", message.body)
        assertEquals(listOf("one", "two"), message.images.map { it.name })
        assertEquals(listOf("one", "two"), message.images.map { it.read()!!.decodeToString() })
    }

    @Test fun legacyExternalMmsReadsInlinePhotoBytes() {
        val message = SmsIeBackup.parse("""[{"m_type":132,"sender_address":{"address":"555"},"parts":[
            {"ct":"image/png","_data":"first","binary_data":"YQ=="},
            {"ct":"image/jpeg","_data":"second","binary_data":"Yg=="}]}]""").messages.single()
        assertEquals(listOf("a", "b"), message.images.map { it.read()!!.decodeToString() })
    }

    @Test fun restoredFilesTakePrecedenceOverOriginalDeviceProviderIds() {
        val photos = listOf("content://app/first", "content://app/second")
        val m = Message(1, 2, "", 3, false, "received", "image", "content://mms/part/1",
            imagePartIds = listOf(1, 2), storedPhotoUris = photos)
        assertEquals(photos, m.photoUris)
        assertEquals(listOf("content://mms/part/1", "content://mms/part/2"), m.copy(storedPhotoUris = emptyList()).photoUris)
    }
}
