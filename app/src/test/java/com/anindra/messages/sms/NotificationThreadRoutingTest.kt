package com.anindra.messages.sms

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationThreadRoutingTest {
    private fun source(path: String): String =
        File("src/main/java/com/anindra/messages/$path.kt").readText()

    @Test fun incomingMessagesCarryTheirStoredThreadThroughNotificationActions() {
        val sms = source("sms/SmsReceiver")
        assertTrue(sms.contains("val (conversationId, messageId) = repo.receiveMessage("))
        assertTrue(sms.contains("NotificationHelper.show(context, address, body, conversationId, messageId, subId)"))
        val helper = source("sms/SmsSupport")
        for (intent in listOf("tapIntent", "replyData", "markReadData", "deleteData")) {
            assertTrue(intent, helper.contains("$intent.putExtra(EXTRA_CONVERSATION_ID, convoId)"))
        }
        for (receiver in listOf("MarkReadReceiver", "DeleteMessageReceiver", "QuickReplyReceiver")) {
            assertTrue(receiver, source("sms/$receiver").contains("NotificationHelper.conversationId(intent)"))
        }
    }
}
