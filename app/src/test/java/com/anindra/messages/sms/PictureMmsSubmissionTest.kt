package com.anindra.messages.sms

import com.anindra.messages.mms.FittedAttachment
import com.anindra.messages.mms.SendAddressSource
import com.anindra.messages.mms.SendHeaderPolicy
import com.anindra.messages.mms.SendReqBuilder
import com.anindra.messages.mms.SendReqOutcome
import com.anindra.messages.mms.SendReqRequest
import com.anindra.messages.mms.net.CarrierProfile
import com.anindra.messages.mms.net.MapCarrierValues
import com.anindra.messages.mms.pdu.HeaderField
import com.anindra.messages.mms.pdu.WspReader
import com.anindra.messages.mms.pdu.PduComposer
import com.anindra.messages.mms.pdu.PduParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureMmsSubmissionTest {
    private val image = byteArrayOf(1, 2, 3)
    private val receiver = "+15550100002"
    private val sender = "+15550100001"

    private fun submit(from: String? = sender): ByteArray {
        val request = SendReqRequest(
            listOf(receiver), "Caption", listOf(FittedAttachment("image/png", image)),
            CarrierProfile(MapCarrierValues(emptyMap()), null), 1, SendHeaderPolicy.DEFAULT,
        )
        val built = SendReqBuilder.build(request, SendAddressSource { from }, 1700000000L) as SendReqOutcome.Built
        return requireNotNull(PduComposer.compose(built.pdu))
    }

    @Test fun explicitPhoneAddressesAreTypedAndTheStoredAddressIsBare() {
        val bytes = submit()
        val wire = bytes.toString(Charsets.ISO_8859_1)
        assertTrue(wire.contains("$sender/TYPE=PLMN\u0000"))
        assertTrue(wire.contains("$receiver/TYPE=PLMN\u0000"))
        val parsed = requireNotNull(PduParser(bytes).parse())
        assertEquals(sender, parsed.from?.text)
        assertEquals(receiver, parsed.to.single().text)
    }

    @Test fun unknownLineUsesTheInsertAddressToken() {
        val wire = submit(null).toString(Charsets.ISO_8859_1)
        assertTrue(wire.contains("\u0089\u0001\u0081"))
        assertFalse(wire.contains("$sender/TYPE=PLMN"))
    }

    @Test fun sendRequestUsesPlatformHeaderOrder() {
        val reader = WspReader(submit())
        val fields = mutableListOf<Int>()
        while (true) {
            val field = reader.readOctet()
            fields.add(field)
            if (field == HeaderField.CONTENT_TYPE) break
            when (field) {
                HeaderField.TRANSACTION_ID -> reader.readTextString()
                HeaderField.DATE, HeaderField.MESSAGE_SIZE -> reader.readLongInteger()
                HeaderField.FROM, HeaderField.TO, HeaderField.EXPIRY -> reader.skip(reader.readValueLength())
                else -> reader.readOctet()
            }
        }
        assertEquals(
            listOf(
                HeaderField.MESSAGE_TYPE, HeaderField.TRANSACTION_ID, HeaderField.MMS_VERSION,
                HeaderField.DATE, HeaderField.FROM, HeaderField.TO, HeaderField.MESSAGE_CLASS,
                HeaderField.EXPIRY, HeaderField.PRIORITY, HeaderField.DELIVERY_REPORT,
                HeaderField.READ_REPORT, HeaderField.CONTENT_TYPE,
            ),
            fields,
        )
    }

    @Test fun outgoingHeadersAndMultipartReferencesSurviveSerialization() {
        val parsed = requireNotNull(PduParser(submit()).parse())
        assertNull(parsed.messageSize)
        val body = requireNotNull(parsed.body)
        val smil = requireNotNull(body.smil)
        val markup = requireNotNull(smil.data).decodeToString()
        assertNotNull(smil.contentLocation)
        for (part in body.parts().filterNot { it.isSmil }) {
            val location = requireNotNull(part.contentLocation)
            assertTrue("SMIL does not reference $location", markup.contains("src=\"$location\""))
        }
        assertArrayEquals(image, body.attachments.single().data)
        assertEquals("Caption", body.text?.data?.decodeToString())
    }
}
