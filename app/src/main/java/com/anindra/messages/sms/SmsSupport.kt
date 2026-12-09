package com.anindra.messages.sms

import com.anindra.messages.mms.SendOutcome
import com.anindra.messages.mms.SendRejection
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import com.anindra.messages.MainActivity
import com.anindra.messages.R
import com.anindra.messages.data.Conversation
import com.anindra.messages.data.Message
import com.anindra.messages.data.MmsSupport
import com.anindra.messages.data.RecipientSend
import com.anindra.messages.data.Repository
import com.anindra.messages.data.NotificationPreview
import com.anindra.messages.data.SettingsStore
import com.anindra.messages.hideUrls
import com.anindra.messages.ui.isPhoneNumber

object NotificationHelper {
    private const val EXTRA_PREVIEW = "notification_preview_level"
    const val EXTRA_MESSAGE_ID = "notification_message_id"
    const val EXTRA_CONVERSATION_ID = "notification_conversation_id"

    fun conversationId(intent: Intent): Long? =
        intent.getLongExtra(EXTRA_CONVERSATION_ID, 0).takeIf { it > 0 }

    // NotificationChannel sound is immutable after creation, so each distinct
    // sound (and the silent case) gets its own channel id. Changing the setting
    // creates a fresh channel with the right tone; the stale variants are deleted.
    private const val CHANNEL_PREFIX = "messages"
    private val CHANNEL_VARIANTS = listOf(
        "${CHANNEL_PREFIX}_default",
        "${CHANNEL_PREFIX}_app",
        "${CHANNEL_PREFIX}_dragon",
        "${CHANNEL_PREFIX}_uf09",
        "${CHANNEL_PREFIX}_uf062",
        "${CHANNEL_PREFIX}_silent",
        CHANNEL_PREFIX,
    )

    private var previewPlayer: android.media.MediaPlayer? = null

    private fun channelId(context: Context): String {
        val app = context.applicationContext as com.anindra.messages.MessagesApplication
        val s = app.repository.settings
        if (!s.receiveSoundEnabled) return "${CHANNEL_PREFIX}_silent"
        return when (s.notificationSound) {
            SettingsStore.NOTIFY_SOUND_APP -> "${CHANNEL_PREFIX}_app"
            SettingsStore.NOTIFY_SOUND_DRAGON -> "${CHANNEL_PREFIX}_dragon"
            SettingsStore.NOTIFY_SOUND_UNIVERSFIELD_09 -> "${CHANNEL_PREFIX}_uf09"
            SettingsStore.NOTIFY_SOUND_UNIVERSFIELD_062 -> "${CHANNEL_PREFIX}_uf062"
            else -> "${CHANNEL_PREFIX}_default"
        }
    }

    fun openChatSoundSettings(context: Context, conversationId: Long): Boolean {
        ensureChannel(context)
        return ChatNotificationChannel.open(context, conversationId, channelId(context))
    }

    private fun channelForChat(context: Context, conversationId: Long?): String =
        conversationId?.takeIf { it > 0 }?.let { ChatNotificationChannel.active(context, it)?.id } ?: channelId(context)

    /** Uri for a picker selection, or null when "Default (system)" is chosen. */
    private fun soundUriFor(context: Context, selection: String): Uri? =
        when (selection) {
            SettingsStore.NOTIFY_SOUND_APP -> resourceUri(context, R.raw.notification_sound)
            SettingsStore.NOTIFY_SOUND_DRAGON -> resourceUri(context, R.raw.dragon_studio)
            SettingsStore.NOTIFY_SOUND_UNIVERSFIELD_09 -> resourceUri(context, R.raw.universfield_09)
            SettingsStore.NOTIFY_SOUND_UNIVERSFIELD_062 -> resourceUri(context, R.raw.universfield_062)
            else -> null
        }

    /** The user-selected receive sound, or the system default when "Default" is picked. */
    private fun selectedSoundUri(context: Context): Uri? =
        soundUriFor(context, (context.applicationContext as com.anindra.messages.MessagesApplication)
            .repository.settings.notificationSound)

    private fun resourceUri(context: Context, resId: Int): Uri =
        Uri.parse("android.resource://${context.packageName}/$resId")

    /** Plays the given picker selection so the user hears it before confirming. */
    fun previewNotificationSound(context: Context, selection: String) {
        try {
            previewPlayer?.stop()
            previewPlayer?.release()
            val uri = soundUriFor(context, selection)
            if (uri != null) {
                val mp = android.media.MediaPlayer()
                mp.setDataSource(context, uri)
                mp.setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                mp.setOnCompletionListener { previewPlayer?.release(); previewPlayer = null }
                mp.prepareAsync()
                mp.setOnPreparedListener { it.start() }
                previewPlayer = mp
            } else {
                android.media.RingtoneManager.getRingtone(
                    context,
                    android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                )?.play()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * (Re)creates the notification channel using the system default notification
     * sound unless the user picked a bundled tone. When the "Receive sound"
     * setting is off the channel plays a bundled silent clip instead of null:
     * Android demotes sound-less channels to low importance and never heads-up
     * them, while a silent tone keeps IMPORTANCE_HIGH so the popup still appears.
     * createNotificationChannel() upserts in place, so this is safe to call on
     * every post and reflects live setting changes (the sound must be set
     * EXPLICITLY, or an update leaves a legacy custom tone in place).
     */
    /** Grouped per conversation, so expanding shows the recent messages from
     *  this sender rather than one long body. notify() replaces the record, so
     *  the history is re-read every time rather than appended to. */
    private fun groupedStyle(
        context: Context,
        app: com.anindra.messages.MessagesApplication,
        convoId: Long,
        messageId: Long,
        senderName: String,
        fallbackText: String,
        imageUri: String? = null
    ): NotificationCompat.Style {
        val hideLinks = app.repository.settings.hideLinks
        val person = Person.Builder().setName(senderName)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_stat_message))
            .build()
        val me = Person.Builder().setName(context.getString(R.string.notif_you))
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_stat_message))
            .build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle(senderName)

        val history = app.repository.notificationHistory(convoId, messageId, NotificationHistory.MAX_LINES)
        // A picture-only MMS has a blank body: it gets a label instead of an
        // empty row, and the picture itself rides along as message data.
        val photoLabel = context.getString(R.string.notif_photo)
        val lines = NotificationHistory.window(
            if (history.isEmpty()) {
                listOf(
                    NotificationLine(
                        fallbackText, System.currentTimeMillis(), false,
                        isImage = imageUri != null, imageUri = imageUri
                    )
                )
            } else history.map {
                NotificationLine(
                    if (hideLinks) hideUrls(it.text) else it.text,
                    it.timestamp,
                    fromMe = false,
                    isImage = it.isImage,
                    imageUri = it.imageUri
                )
            }
        )
        // Only the newest picture is prepared: copying every one would be work
        // on a receiver thread for lines that sit below the visible one.
        val newestImage = lines.lastOrNull { it.isImage }
        lines.forEach {
            val text = if (it.text.isBlank() && it.isImage) photoLabel else it.text
            val message = NotificationCompat.MessagingStyle.Message(
                text, it.timestamp, if (it.fromMe) me else person
            )
            if (it === newestImage && it.imageUri != null) {
                NotificationImage.prepare(context, it.imageUri)?.let { uri ->
                    message.setData(NotificationImage.MIME, uri)
                }
            }
            style.addMessage(message)
        }
        return style
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val app = context.applicationContext as com.anindra.messages.MessagesApplication
        val soundOn = app.repository.settings.receiveSoundEnabled
        val id = channelId(context)
        recoverDemotedChannel(nm, id)
        nm.createNotificationChannel(
            NotificationChannel(
                id, context.getString(R.string.notification_channel_title), NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                if (soundOn) {
                    setSound(
                        selectedSoundUri(context)
                            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
                        android.app.Notification.AUDIO_ATTRIBUTES_DEFAULT
                    )
                } else {
                    setSound(resourceUri(context, R.raw.silent), android.app.Notification.AUDIO_ATTRIBUTES_DEFAULT)
                }
            }
        )
        // Drop the channels for the other selections so the system settings list
        // stays a single "Messages" entry.
        CHANNEL_VARIANTS.filter { it != id }.forEach { nm.deleteNotificationChannel(it) }
    }

    /**
     * createNotificationChannel() upserts, and an upsert cannot raise importance
     * once the user has touched the channel — so a demotion is permanent. The
     * only recovery is delete-then-recreate. IMPORTANCE_DEFAULT is left alone:
     * a user who deliberately quieted the app keeps their choice, and only a
     * channel that has fallen below it (the broken state) is rebuilt.
     */
    private fun recoverDemotedChannel(nm: NotificationManager, id: String) {
        val existing = nm.getNotificationChannel(id) ?: return
        if (existing.importance >= NotificationManager.IMPORTANCE_DEFAULT) return
        nm.deleteNotificationChannel(id)
    }

    /** The live importance of the active channel, for Diagnostics and tests. */
    internal fun channelImportance(context: Context): Int =
        context.getSystemService(NotificationManager::class.java)
            ?.getNotificationChannel(channelId(context))
            ?.importance
            ?: NotificationManager.IMPORTANCE_NONE

    private fun canPost(context: Context): Boolean {
        val app = context.applicationContext as com.anindra.messages.MessagesApplication
        if (!app.repository.settings.notificationsEnabled) return false
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        return true
    }

    @Synchronized
    fun show(context: Context, from: String, body: String, conversationId: Long,
             messageId: Long, subscriptionId: Int, imageUri: String? = null) {
        val app = context.applicationContext as com.anindra.messages.MessagesApplication
        val convoId = conversationId
        if (app.repository.isConversationVisible(convoId)) return

        // create the channel before any early-return: notify() with an unknown
        // channel id is a silent no-op, so the first-ever post must have it ready
        ensureChannel(context)
        if (!canPost(context)) return

        if (!app.repository.getConversationNotificationsEnabledBlocking(convoId)) return

        // stable per-conversation id: hashCode collisions between different
        // senders would otherwise overwrite each other's PendingIntents and
        // dismiss the wrong notification on quick-reply
        val notifId = convoId.toInt()
        val reqCode = notifId and 0x7FFFFFFF

        val preview = app.repository.settings.notificationPreview

        val tapIntent = Intent(context, MainActivity::class.java)
        tapIntent.putExtra("open_conversation_address", from)
        tapIntent.putExtra(EXTRA_CONVERSATION_ID, convoId)
        tapIntent.setPackage(context.packageName)
        tapIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(
            context, reqCode,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // The reply action must be backed by a MUTABLE PendingIntent (RemoteInput
        // is silently dropped otherwise on Android 15+), so the wrapped Intent
        // carries an explicit component + package. It is built with plain
        // statements in this method (no helper, no apply-block) and the notify()
        // sink is inlined below, so CodeQL's intra-procedural explicit-intent
        // sanitizer can see the whole flow.
        val replyData = Intent(context, QuickReplyReceiver::class.java)
        replyData.action = QuickReplyReceiver.ACTION_REPLY
        replyData.data = Uri.parse("messages://notification/reply/$messageId")
        replyData.putExtra(QuickReplyReceiver.EXTRA_SUBSCRIPTION_ID, subscriptionId)
        replyData.putExtra(EXTRA_MESSAGE_ID, messageId)
        replyData.setPackage(context.packageName)
        replyData.putExtra(QuickReplyReceiver.EXTRA_ADDRESS, from)
        replyData.putExtra(QuickReplyReceiver.EXTRA_FROM, from)
        replyData.putExtra(QuickReplyReceiver.EXTRA_NOTIF_ID, notifId)
        replyData.putExtra(EXTRA_CONVERSATION_ID, convoId)
        val replyIntent = PendingIntent.getBroadcast(
            context, reqCode,
            replyData,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val remoteInput = RemoteInput.Builder("quick_reply").setLabel("Reply").build()

        // Alphanumeric sender IDs cannot receive replies, so no reply action.
        val replyAction = if (com.anindra.messages.data.AddressIdentity.isReplyable(from)) {
            NotificationCompat.Action.Builder(
                R.drawable.ic_reply, "Reply", replyIntent
            ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .addRemoteInput(remoteInput).build()
        } else {
            null
        }

        val markReadData = Intent(context, MarkReadReceiver::class.java)
        markReadData.action = MarkReadReceiver.ACTION_MARK_READ
        markReadData.setPackage(context.packageName)
        markReadData.putExtra(MarkReadReceiver.EXTRA_ADDRESS, from)
        markReadData.putExtra(MarkReadReceiver.EXTRA_NOTIF_ID, notifId)
        markReadData.putExtra(EXTRA_CONVERSATION_ID, convoId)
        val markReadIntent = PendingIntent.getBroadcast(
            context, reqCode + 1000,
            markReadData,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val markReadAction = NotificationCompat.Action.Builder(
            0, "Mark as read", markReadIntent
        ).build()

        val deleteData = Intent(context, DeleteMessageReceiver::class.java)
        deleteData.action = DeleteMessageReceiver.ACTION_DELETE
        deleteData.data = Uri.parse("messages://notification/delete/$messageId")
        deleteData.putExtra(EXTRA_MESSAGE_ID, messageId)
        deleteData.setPackage(context.packageName)
        deleteData.putExtra(DeleteMessageReceiver.EXTRA_ADDRESS, from)
        deleteData.putExtra(DeleteMessageReceiver.EXTRA_NOTIF_ID, notifId)
        deleteData.putExtra(EXTRA_CONVERSATION_ID, convoId)
        val deleteIntent = PendingIntent.getBroadcast(
            context, reqCode + 2000,
            deleteData,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val deleteAction = NotificationCompat.Action.Builder(
            0, context.getString(R.string.notif_action_delete), deleteIntent
        ).build()

        val title = if (preview == NotificationPreview.HIDDEN) context.getString(R.string.notif_title_private)
            else app.repository.contactNameFor(from) ?: from
        val text = when {
            preview != NotificationPreview.FULL -> context.getString(R.string.notif_body_private)
            // A picture-only MMS has no text; an empty text is what made the
            // whole notification blank.
            body.isBlank() && imageUri != null -> context.getString(R.string.notif_photo)
            app.repository.settings.hideLinks -> hideUrls(body)
            else -> body
        }

        // The channel carries the selected tone; the platform plays the channel
        // sound. The per-notification sound is kept in sync so status dumps and
        // any channel-less fallback agree. Note: never setSilent(true) here —
        // it groups the notification under "silent", which suppresses the
        // heads-up popup; the receive-sound-off case is handled by the channel
        // playing the bundled silent clip instead.
        val builder = NotificationCompat.Builder(context, channelForChat(context, convoId))
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            // Launchers that render a count read this field.
            .setNumber(BadgePolicy.badgeCount(BadgePolicy.PER_NOTIFICATION))
            .addExtras(Bundle().apply { putLong(EXTRA_MESSAGE_ID, messageId); putString(EXTRA_PREVIEW, preview.name) })
            .setContentIntent(tap)
        if (preview == NotificationPreview.FULL) {
            builder.setStyle(groupedStyle(context, app, convoId, messageId, title, text, imageUri))
        }
        // A heads-up popup is a peek: on a locked screen the panel stays asleep.
        // Only a full-screen intent is treated as a user-initiated wake, so this
        // is what turns the screen on. Privacy mode suppresses it because the
        // trampoline would otherwise surface content over the keyguard.
        if (preview == NotificationPreview.FULL && shouldWake(app.repository.settings, keyguardLocked(context))) {
            builder.setFullScreenIntent(fullScreenIntent(context, reqCode), true)
        }

        val actionSettings = app.repository.settings
        if (preview == NotificationPreview.FULL && actionSettings.notifActionReply && replyAction != null) builder.addAction(replyAction)
        if (actionSettings.notifActionMarkRead) builder.addAction(markReadAction)
        if (actionSettings.notifActionDelete) builder.addAction(deleteAction)
        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        } catch (_: SecurityException) {
        }
    }

    @Synchronized
    fun dismissIfCurrent(context: Context, notificationId: Int, messageId: Long) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val current = manager.activeNotifications.firstOrNull { it.id == notificationId } ?: return
        if (current.notification.extras.getLong(EXTRA_MESSAGE_ID, 0) == messageId) {
            manager.cancel(notificationId)
        }
    }

    /**
     * Whether an incoming message should carry a full-screen intent and wake
     * the device. Pure so it can be unit-tested without a device.
     */
    internal fun shouldWake(
        keyguardLocked: Boolean,
        notificationsEnabled: Boolean,
        receiveSoundEnabled: Boolean
    ): Boolean =
        keyguardLocked && notificationsEnabled && receiveSoundEnabled

    /** Same policy, reading the three inputs off the settings store. */
    internal fun shouldWake(settings: SettingsStore, keyguardLocked: Boolean): Boolean =
        shouldWake(
            keyguardLocked = keyguardLocked,
            notificationsEnabled = settings.notificationsEnabled,
            receiveSoundEnabled = settings.receiveSoundEnabled
        )

    private fun keyguardLocked(context: Context): Boolean =
        context.getSystemService(android.app.KeyguardManager::class.java)
            ?.isKeyguardLocked == true

    /**
     * Target for the full-screen intent. A dedicated trampoline rather than
     * MainActivity: the platform FSI policy requires the activity not be the
     * app's primary launch target, and a real lock screen takeover is not the
     * same as cold-launching the app.
     */
    private fun fullScreenIntent(context: Context, reqCode: Int): PendingIntent {
        val data = Intent(context, FullScreenSmsActivity::class.java)
        data.action = FullScreenSmsActivity.ACTION_SHOW
        data.setPackage(context.packageName)
        return PendingIntent.getActivity(context, reqCode + 3000, data, PendingIntent.FLAG_IMMUTABLE)
    }

    /** Posted when an outgoing SMS/MMS fails to hand off to the radio. */
    @Synchronized
    fun showSendFailed(context: Context, to: String, conversationId: Long? = null) {
        ensureChannel(context)
        if (!canPost(context)) return

        val app = context.applicationContext as com.anindra.messages.MessagesApplication
        val convoId = conversationId ?: app.repository.conversationIdForAddress(to)
        if (convoId != null && !app.repository.getConversationNotificationsEnabledBlocking(convoId)) return
        val failId = (convoId ?: to.hashCode().toLong()).toInt()

        // "failed" tag decouples failure notifications from incoming-message ids
        val tapIntent = Intent(context, MainActivity::class.java)
        tapIntent.putExtra("open_conversation_address", to)
        if (convoId != null) tapIntent.putExtra(EXTRA_CONVERSATION_ID, convoId)
        tapIntent.setPackage(context.packageName)
        tapIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        tapIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val tap = PendingIntent.getActivity(
            context, failId and 0x7FFFFFFF,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val preview = app.repository.settings.notificationPreview
        val failText = if (preview == NotificationPreview.HIDDEN) context.getString(R.string.notif_send_fail_private)
            else String.format(context.getString(R.string.notif_send_fail), to)

        val notif = NotificationCompat.Builder(context, channelForChat(context, convoId))
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(context.getString(R.string.notif_not_delivered))
            .setContentText(failText)
            .addExtras(Bundle().apply { putString(EXTRA_PREVIEW, preview.name) })
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()

        try {
            NotificationManagerCompat.from(context).notify("failed", failId, notif)
        } catch (_: SecurityException) {
        }
    }

    @Synchronized
    fun dismissExposedPreviews(context: Context, preview: NotificationPreview) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.activeNotifications.forEach { posted ->
            val extras = posted.notification.extras
            if (posted.tag == "failed" || extras.containsKey(EXTRA_MESSAGE_ID)) {
                val previous = NotificationPreview.resolve(extras.getString(EXTRA_PREVIEW), false)
                if (previous.ordinal < preview.ordinal) manager.cancel(posted.tag, posted.id)
            }
        }
    }

    fun clearConversationNotification(
        context: Context,
        conversationId: Long?,
        address: String? = null
    ) {
        val ids = BadgePolicy.idsToDismiss(conversationId, address?.hashCode()) ?: return
        val nm = NotificationManagerCompat.from(context)
        nm.cancel(ids.first)
        nm.cancel("failed", ids.second)
    }

    fun playSentSound(context: Context) = playSound(context)

    private fun playSound(context: Context) {
        val app = context.applicationContext as com.anindra.messages.MessagesApplication
        if (!app.repository.settings.sendSoundEnabled) return
        try {
            val uri = Uri.parse("android.resource://${context.packageName}/${R.raw.notification_sound}")
            val mp = android.media.MediaPlayer()
            mp.setDataSource(context, uri)
            mp.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setOnCompletionListener { it.release() }
            mp.prepareAsync()
            mp.setOnPreparedListener { it.start() }
        } catch (_: Exception) {
        }
    }
}

object SmsSender {
    internal suspend fun handOffText(context: Context, repo: Repository, convo: Conversation, stored: Message) {
        if (repo.settings.soundsEnabled) NotificationHelper.playSentSound(context)
        if (stored.transport == MmsSupport.TRANSPORT_MMS) {
            sendGroupMms(context, repo, stored)
            return
        }
        val recipients = repo.conversationRecipients(convo.id)
            .filter { isPhoneNumber(it) }
            .ifEmpty { listOf(convo.address) }
        if (recipients.size > 1) sendGroup(context, repo, stored, recipients)
        else sendDirect(context, repo, stored, recipients.single())
    }

    internal suspend fun handOffMedia(
        context: Context,
        repo: Repository,
        convo: Conversation,
        stored: Message,
        smallerPhotos: Boolean = false
    ) {
        sendStoredMms(context, repo, stored, stored.outgoingMediaUris.map(Uri::parse), convo.address, smallerPhotos)
    }


    internal fun manager(context: Context, subscriptionId: Int): android.telephony.SmsManager {
        val sm = context.getSystemService(android.telephony.SmsManager::class.java)
        if (subscriptionId == -1) return sm
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            sm.createForSubscriptionId(subscriptionId)
        } else {
            legacyManagerForSubscription(subscriptionId)
        }
    }

    // getSmsManagerForSubscriptionId is the only per-SIM API on 29-30 and is
    // deprecated on S+; reflect to avoid compiling against the deprecated call.
    private fun legacyManagerForSubscription(subscriptionId: Int): android.telephony.SmsManager =
        android.telephony.SmsManager::class.java
            .getMethod("getSmsManagerForSubscriptionId", Int::class.javaPrimitiveType)
            .invoke(null, subscriptionId) as android.telephony.SmsManager

    /**
     * Sends via the framework with sent/delivery callbacks; SmsStatusReceiver
     * receives them and flips the stored row to sent/failed/delivered.
     */
    private fun submit(context: Context, sm: android.telephony.SmsManager, messageId: Long,
        target: RecipientSend, parts: ArrayList<String>): Boolean = try {
        fun callback(action: String, part: Int): PendingIntent {
            val intent = Intent(action)
                .setPackage(context.packageName)
                .setComponent(android.content.ComponentName(context, SmsStatusReceiver::class.java))
                .setData(Uri.Builder().scheme("messages-status").authority("sms")
                    .appendPath(messageId.toString()).appendPath(target.address).appendPath(target.attempt.toString())
                    .appendPath(part.toString()).build())
                .putExtra(SmsStatusReceiver.EXTRA_MESSAGE_ID, messageId)
                .putExtra("recipient", target.address).putExtra("attempt", target.attempt)
                .putExtra("part", part).putExtra("count", parts.size)
            val flags = when {
                action == SmsStatusReceiver.ACTION_SMS_SENT -> PendingIntent.FLAG_IMMUTABLE
                android.os.Build.VERSION.SDK_INT >= 31 -> PendingIntent.FLAG_MUTABLE
                else -> 0
            }
            return PendingIntent.getBroadcast(context, 0, intent, flags)
        }
        val sent = ArrayList(parts.indices.map { callback(SmsStatusReceiver.ACTION_SMS_SENT, it) })
        val delivered = if (target.reportsRequested == true)
            ArrayList(parts.indices.map { callback(SmsStatusReceiver.ACTION_SMS_DELIVERED, it) }) else null
        val dest = normalizeAddress(target.address)
        if (parts.size == 1) sm.sendTextMessage(dest, null, parts.first(), sent.first(), delivered?.first())
        else sm.sendMultipartTextMessage(dest, null, parts, sent, delivered)
        true
    } catch (_: Exception) {
        false
    }

    suspend fun sendDirect(context: Context, repo: Repository, msg: Message, address: String,
        retry: Boolean = false): Boolean =
        sendTracked(context, repo, msg, listOf(address), direct = true, retry = retry)

    suspend fun sendGroupMms(context: Context, repo: Repository, msg: Message): Boolean =
        sendStoredMms(context, repo, msg, emptyList())

    suspend fun sendStoredMms(context: Context, repo: Repository, msg: Message, media: List<Uri>,
        failureAddress: String? = null, smallerPhotos: Boolean = false): Boolean {
        val recipients = repo.mmsRecipientsForSend(msg)
        val outcome = if (recipients.isNullOrEmpty()) {
            SendOutcome.Rejected(SendRejection.NO_RECIPIENTS)
        } else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            MmsSender.send(context, msg.id, recipients, media, msg.body, msg.subId, smallerPhotos)
        }
        val error = when (outcome) {
            is SendOutcome.Queued, is SendOutcome.Sent -> return true
            is SendOutcome.Failed -> outcome.resultCode
            is SendOutcome.Rejected -> if (recipients == null) MmsSupport.UNKNOWN_RECIPIENTS else MmsSendFailure.localCode(outcome.reason, if (msg.richParts.isEmpty()) media.size else 0)
        }
        repo.markMessageStatusSuspend(msg.id, "failed", error, (outcome as? SendOutcome.Failed)?.httpStatus ?: 0)
        val address = failureAddress ?: repo.conversationByIdSuspend(msg.conversationId)?.address
        if (address != null) NotificationHelper.showSendFailed(context, address, msg.conversationId)
        return false
    }

    suspend fun sendGroup(context: Context, repo: Repository, msg: Message, recipients: List<String>, retry: Boolean = false): Boolean {
        val eligible = if (retry) msg.recipientSends.filter { it.failed && !repo.isAddressBlocked(it.address) }
            .map { it.address } else recipients
        return sendTracked(context, repo, msg, eligible, direct = false, retry = retry)
    }

    private suspend fun sendTracked(context: Context, repo: Repository, msg: Message, recipients: List<String>,
        direct: Boolean, retry: Boolean): Boolean {
        val prepared = try {
            val sm = manager(context, msg.subId)
            val parts = sm.divideMessage(msg.body)
            if (parts.isEmpty()) null else sm to parts
        } catch (_: Exception) { null }
        val targets = repo.claimSmsRecipients(msg.id, recipients, retry, msg.subId, direct,
            prepared?.second?.size ?: 1, repo.settings.deliveryReportsEnabled)
        var accepted = false
        for (target in targets) {
            if (prepared != null && !repo.isAddressBlocked(target.address) &&
                submit(context, prepared.first, msg.id, target, prepared.second)) {
                accepted = true
            } else {
                val effects = repo.recordSmsResult(msg.id, target.address, target.attempt, 0, target.parts,
                    sentError = android.telephony.SmsManager.RESULT_ERROR_GENERIC_FAILURE)
                if (effects.notifyFailed) NotificationHelper.showSendFailed(context, target.address, msg.conversationId)
            }
        }
        return accepted
    }

    /**
     * A one-off SMS with no stored row and no status callback, for the reaction
     * fallback (issue #188): the recipient should see a plain text, but the
     * sending side must not show it as a message in its own chat.
     */
    fun sendRaw(
        context: Context,
        address: String,
        body: String,
        subscriptionId: Int = -1
    ): Boolean = try {
        val sm = manager(context, subscriptionId)
        val dest = normalizeAddress(address)
        val parts = sm.divideMessage(body)
        if (parts.size <= 1) {
            sm.sendTextMessage(dest, null, body, null, null)
        } else {
            sm.sendMultipartTextMessage(dest, null, parts, null, null)
        }
        true
    } catch (_: Exception) {
        false
    }

    /** Strips formatting from a stored phone address; keeps digits and a
     *  leading '+'. Non-numeric (alphanumeric sender ID) addresses are returned
     *  trimmed rather than reduced to their digits (issue #207). */
    private fun normalizeAddress(address: String): String {
        val digits = address.filter { it.isDigit() }
        if (digits.isEmpty() || address.any { it.isLetter() }) return address.trim()
        return if (address.trimStart().startsWith("+")) "+$digits" else digits
    }
}
