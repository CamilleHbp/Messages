package com.anindra.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.anindra.messages.MessagesApplication
import com.anindra.messages.data.SimCards
import com.anindra.messages.data.SimSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class QuickReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra(EXTRA_ADDRESS) ?: return
        val from = intent.getStringExtra(EXTRA_FROM) ?: address
        if (!com.anindra.messages.data.AddressIdentity.isReplyable(address)) return
        val replyText = extractReplyText(intent) ?: return
        // NotificationHelper passes the exact id it posted under; the hashCode
        // fallback covers stale intents from before the id scheme changed
        val notificationId = intent.getIntExtra(EXTRA_NOTIF_ID, from.hashCode())

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MessagesApplication
                val repo = app.repository

                val targetId = NotificationHelper.conversationId(intent)
                val convoId = targetId ?: repo.conversationIdForAddress(address) ?: repo.getOrCreateConversationBlocking(address)
                val conversation = repo.conversationByIdSuspend(convoId) ?: return@launch
                val subId = SimSelection.reply(conversation.preferredReplySim,
                    intent.getIntExtra(EXTRA_SUBSCRIPTION_ID, -1), repo.settings.simSubscriptionId, SimCards.knownActive(context))
                val message = repo.sendText(convoId, replyText, subId)

                if (message != null) {
                    try {
                        NotificationHelper.dismissIfCurrent(context, notificationId, intent.getLongExtra(NotificationHelper.EXTRA_MESSAGE_ID, 0))
                    } catch (_: SecurityException) {
                    }
                    if (message.transport == com.anindra.messages.data.MmsSupport.TRANSPORT_MMS)
                        SmsSender.sendGroupMms(context, repo, message)
                    else SmsSender.sendDirect(context, repo, message, address)
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun extractReplyText(intent: Intent): String? {
        val results = RemoteInput.getResultsFromIntent(intent)
        return results?.getCharSequence("quick_reply")?.toString()
    }

    companion object {
        const val EXTRA_SUBSCRIPTION_ID = "notification_subscription_id"
        const val ACTION_REPLY = "com.anindra.messages.QUICK_REPLY"
        const val EXTRA_ADDRESS = "address"
        const val EXTRA_FROM = "from"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
