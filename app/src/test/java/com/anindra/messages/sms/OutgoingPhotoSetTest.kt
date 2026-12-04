package com.anindra.messages.sms

import com.anindra.messages.mms.*
import com.anindra.messages.mms.net.CarrierProfile
import com.anindra.messages.mms.pdu.PduParser
import org.junit.Assert.*
import org.junit.Test

class OutgoingPhotoSetTest {
    @Test fun oneWireRequestKeepsOrderUniqueNamesAndOneCaption() {
        val profile = CarrierProfile(com.anindra.messages.mms.net.MapCarrierValues(emptyMap()), null)
        val images = listOf(FittedAttachment("image/png", byteArrayOf(11)), FittedAttachment("image/png", byteArrayOf(22)))
        val request = SendReqRequest(listOf("+15551234567"), "hello", images, profile, 1, SendHeaderPolicy.DEFAULT)
        val built = SendReqBuilder.build(request, SendAddressSource { null }, 100) as SendReqOutcome.Built
        val wire = com.anindra.messages.mms.pdu.PduComposer.compose(built.pdu)!!
        val parts = PduParser(wire).parse()!!.body!!.parts()
        assertEquals(listOf("application/smil", "image/png", "text/plain", "image/png"), parts.map { it.contentType })
        assertEquals(listOf(11.toByte(), 22.toByte()), parts.filter { it.contentType == "image/png" }.map { it.data!!.single() })
        assertEquals("hello", parts[2].data!!.decodeToString())
        val names = listOf(parts[1], parts[3]).map { it.contentLocation!! }
        assertEquals(2, names.distinct().size)
        val smil = parts.first().data!!.decodeToString()
        assertTrue(names.all { smil.contains("src=\"$it\"") })
        assertEquals(2, Regex("<par[ >]").findAll(smil).count())
    }
}
