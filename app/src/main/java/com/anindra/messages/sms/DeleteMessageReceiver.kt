package com.anindra.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.anindra.messages.MessagesApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Trashes the incoming message identified by its notification
 * (#285). Deleting means moving to Trash, so it stays recoverable there.
 */
class DeleteMessageReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val convoId = NotificationHelper.conversationId(intent) ?: return
        val messageId = intent.getLongExtra(NotificationHelper.EXTRA_MESSAGE_ID, 0)
        if (messageId <= 0) return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, convoId.toInt())

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MessagesApplication
                val repo = app.repository
                if (repo.trashNotifiedMessage(convoId, messageId)) {
                    NotificationHelper.dismissIfCurrent(context, notifId, messageId)
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_DELETE = "com.anindra.messages.NOTIFICATION_DELETE"
        const val EXTRA_ADDRESS = "address"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
