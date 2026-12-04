package com.anindra.messages.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ScheduledPhotosTest {
    @Test fun keepsEveryByteInCursorSizedOrderedChunks() {
        val original = ByteArray(ScheduledPhotos.CHUNK_BYTES * 3 + 5) { (it * 31).toByte() }
        val restored = ByteArrayOutputStream()
        val lengths = mutableListOf<Int>()
        ScheduledPhotos.writeChunks(original.inputStream()) { index, bytes ->
            assertEquals(lengths.size, index)
            restored.write(bytes)
            lengths += bytes.size
        }
        assertEquals(listOf(65536, 65536, 65536, 5), lengths)
        assertArrayEquals(original, restored.toByteArray())
    }

    @Test fun refusesEmptyPhotoInsteadOfSendingCaptionAlone() {
        assertThrows(IOException::class.java) {
            ScheduledPhotos.writeChunks(byteArrayOf().inputStream()) { _, _ -> fail() }
        }
    }
}
