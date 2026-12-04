package com.anindra.messages.sms

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.anindra.messages.R

internal object ChatNotificationChannel {
    fun id(conversationId: Long): String {
        require(conversationId > 0)
        return "messages_chat_$conversationId"
    }

    fun active(context: Context, conversationId: Long): NotificationChannel? =
        context.getSystemService(NotificationManager::class.java)?.getNotificationChannel(id(conversationId))

    fun open(context: Context, conversationId: Long, defaultId: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val channelId = id(conversationId)
        val exists = manager.getNotificationChannel(channelId) != null
        if (!exists) {
            val defaultChannel = manager.getNotificationChannel(defaultId) ?: return false
            val channel = NotificationChannel(channelId, context.getString(R.string.chat_sound_channel, conversationId), defaultChannel.importance)
            channel.setSound(defaultChannel.sound, defaultChannel.audioAttributes)
            channel.vibrationPattern = defaultChannel.vibrationPattern
            channel.enableVibration(defaultChannel.shouldVibrate())
            channel.setShowBadge(defaultChannel.canShowBadge())
            manager.createNotificationChannel(channel)
        }
        return try {
            context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId))
            true
        } catch (_: android.content.ActivityNotFoundException) {
            if (!exists) manager.deleteNotificationChannel(channelId)
            false
        }
    }

    fun reset(context: Context, conversationId: Long) {
        context.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(id(conversationId))
    }
}
