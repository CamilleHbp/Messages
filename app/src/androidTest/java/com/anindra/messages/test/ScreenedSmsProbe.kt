package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Telephony
import com.anindra.messages.MessagesApplication
import com.anindra.messages.sms.SmsReceiver
import java.io.ByteArrayOutputStream
import java.io.Serializable
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.runBlocking

class ScreenedSmsProbe : Instrumentation() {
    private lateinit var args: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    override fun onStart() {
        val result = runCatching {
            runOnMainSync {}
            val repo = (targetContext.applicationContext as MessagesApplication).repository
            when (requireNotNull(args.getString("action"))) {
                "sms" -> {
                    val number = requireNotNull(args.getString("number"))
                    val text = requireNotNull(args.getString("body"))
                    val sms = Intent(Telephony.Sms.Intents.SMS_DELIVER_ACTION).apply {
                        putExtra("format", "3gpp")
                        putExtra("pdus", arrayOf(deliverPdu(number, text)) as Serializable)
                    }
                    val decoded = Telephony.Sms.Intents.getMessagesFromIntent(sms).single()
                    check(decoded.originatingAddress == number && decoded.messageBody == text)
                    runBlocking { deliver(sms) }
                }
                "import" -> repo.importDownloadedMms()
                "restore" -> repo.returnBlockedMessageToChat(requireNotNull(args.getString("message")).toLong())
                else -> error("unknown test operation")
            }
        }
        finish(Activity.RESULT_OK, Bundle().apply {
            putString("screening", result.exceptionOrNull()?.stackTraceToString() ?: "PASS")
        })
    }

    // Exercise the same suspend entry on the previous released APK and the candidate.
    // onReceive's goAsync() requires a framework-owned PendingResult.
    private suspend fun deliver(intent: Intent): Unit = suspendCoroutineUninterceptedOrReturn { continuation ->
        val method = SmsReceiver::class.java.getDeclaredMethod(
            "processIncoming", Context::class.java, Intent::class.java, Continuation::class.java
        ).apply { isAccessible = true }
        method.invoke(SmsReceiver(), targetContext, intent, continuation)
    }

    private fun deliverPdu(address: String, body: String): ByteArray {
        val digits = address.removePrefix("+")
        val encoded = body.toByteArray(Charsets.UTF_16BE)
        require(digits.length in 1..15 && digits.all(Char::isDigit) && encoded.size <= 140)
        return ByteArrayOutputStream().apply {
            write(0) // SMSC supplied by modem
            write(0x04) // SMS-DELIVER
            write(digits.length)
            write(0x91) // international number
            for (pair in digits.chunked(2)) {
                val high = pair.getOrNull(1)?.digitToInt() ?: 15
                write((high shl 4) or pair[0].digitToInt())
            }
            write(0)
            write(8) // UCS-2
            write(byteArrayOf(0x62, 0x21, 0x40, 0x21, 0, 0, 0))
            write(encoded.size)
            write(encoded)
        }.toByteArray()
    }
}
