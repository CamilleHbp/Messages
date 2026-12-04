package com.anindra.messages.mms.fit

import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.CRC32
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PngImageChunksTest {
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC"
    )

    @Test
    fun acceptsPlainImageAndStandardColorData() {
        assertTrue(ImageAttachmentFitter.hasOnlyPngImageChunks(png))
        assertTrue(ImageAttachmentFitter.hasOnlyPngImageChunks(withChunk("sRGB", byteArrayOf(0))))
    }

    @Test
    fun excludesEmbeddedMetadataAndUnknownChunks() {
        for (type in listOf("eXIf", "tEXt", "zTXt", "iTXt", "iCCP", "pRIV")) {
            assertFalse(type, ImageAttachmentFitter.hasOnlyPngImageChunks(withChunk(type, byteArrayOf(42))))
        }
    }

    @Test
    fun rejectsTrailingBytesShortFilesAndInvalidChunkLengths() {
        assertFalse(ImageAttachmentFitter.hasOnlyPngImageChunks(png + byteArrayOf(1)))
        assertFalse(ImageAttachmentFitter.hasOnlyPngImageChunks(png.copyOf(png.size - 1)))
        assertFalse(ImageAttachmentFitter.hasOnlyPngImageChunks(ByteArray(7)))
        for (length in listOf(-1, Int.MAX_VALUE)) {
            val corrupt = png.clone()
            ByteBuffer.wrap(corrupt).putInt(8, length)
            assertFalse(ImageAttachmentFitter.hasOnlyPngImageChunks(corrupt))
        }
    }

    private fun withChunk(type: String, data: ByteArray): ByteArray {
        val payload = type.toByteArray(Charsets.US_ASCII) + data
        val checksum = CRC32().apply { update(payload) }
        val chunk = ByteBuffer.allocate(data.size + 12)
            .putInt(data.size).put(payload).putInt(checksum.value.toInt()).array()
        val afterHeader = 33
        return png.copyOfRange(0, afterHeader) + chunk + png.copyOfRange(afterHeader, png.size)
    }
}
