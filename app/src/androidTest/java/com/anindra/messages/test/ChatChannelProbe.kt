package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.os.Bundle
import android.os.SystemClock
import com.anindra.messages.MessagesApplication
import com.anindra.messages.R
import com.anindra.messages.sms.ChatNotificationChannel
import com.anindra.messages.sms.NotificationHelper

class ChatChannelProbe : Instrumentation() {
    private lateinit var args: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    override fun onStart() {
        runOnMainSync {}
        val ctx = targetContext
        val repository = (ctx.applicationContext as MessagesApplication).repository
        val manager = requireNotNull(ctx.getSystemService(NotificationManager::class.java))
        val id = requireNotNull(args.getString("chat")).toLong()
        val other = requireNotNull(args.getString("other")).toLong()
        val custom = args.getString("custom") == "true"
        val channel = "messages_chat_$id"
        fun post(chat: Long, sequence: Long): Notification {
            NotificationHelper.show(ctx, "+15550101111", "Private synthetic body", chat, sequence, -1)
            val deadline = SystemClock.elapsedRealtime() + 30_000L
            while (true) {
                val n = manager.activeNotifications.firstOrNull {
                    it.id == chat.toInt() && it.notification.extras.getLong(NotificationHelper.EXTRA_MESSAGE_ID) == sequence
                }?.notification
                if (n != null) {
                    check(n.extras.getCharSequence(Notification.EXTRA_TITLE) == ctx.getString(R.string.notif_title_private))
                    check(n.extras.getCharSequence(Notification.EXTRA_TEXT) == ctx.getString(R.string.notif_body_private))
                    check(!n.extras.containsKey(Notification.EXTRA_MESSAGES))
                    return n
                }
                check(SystemClock.elapsedRealtime() < deadline) { "Android did not post message $sequence for chat $chat" }
                SystemClock.sleep(150)
            }
        }
        val run = runCatching {
            if (args.getString("configure") == "true") {
                if (custom) {
                    var requested: Intent? = null
                    val capture = object : ContextWrapper(ctx) {
                        override fun startActivity(intent: Intent) {
                            requested = intent
                        }
                    }
                    check(NotificationHelper.openChatSoundSettings(capture, id))
                    val intent = requireNotNull(requested)
                    check(intent.action == Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    check(intent.getStringExtra(Settings.EXTRA_CHANNEL_ID) == channel)
                    check(intent.getStringExtra(Settings.EXTRA_APP_PACKAGE) == ctx.packageName)
                    // Resolve and launch the same Intent as the row, from this non-activity context.
                    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } else {
                    ChatNotificationChannel.reset(ctx, id)
                }
            }
            val first = post(id, 501)
            val second = post(other, 502)
            if (custom) {
                check(first.channelId == channel && second.channelId != channel)
                if (args.getString("quiet") == "true") {
                    check(manager.getNotificationChannel(channel).importance < NotificationManager.IMPORTANCE_DEFAULT) {
                        "Posting reset the user's silent channel"
                    }
                }
                manager.cancel(id.toInt())
                repository.setConversationNotificationsEnabled(id, false)
                try {
                    NotificationHelper.show(ctx, "+15550101111", "Muted synthetic body", id, 503, -1)
                    post(other, 504)
                    check(manager.activeNotifications.none { it.id == id.toInt() }) { "Muted chat produced a notification" }
                } finally {
                    repository.setConversationNotificationsEnabled(id, true)
                }
            } else {
                check(first.channelId == second.channelId)
                check(manager.getNotificationChannel(channel) == null)
            }
        }
        manager.cancel(id.toInt())
        manager.cancel(other.toInt())
        finish(if (run.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("result", run.exceptionOrNull()?.toString() ?: "PASS") })
    }
}
