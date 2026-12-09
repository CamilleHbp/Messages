package com.anindra.messages.sms

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.anindra.messages.MessagesApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DelayedMessageSender : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SEND) return
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val deadline = intent.getLongExtra(EXTRA_DEADLINE, -1)
        if (id <= 0 || deadline <= 0) return

        val pendingResult = goAsync()
        val wakeLock = ReceiverWakeLock.acquire(context, "delayed-send")
        CoroutineScope(Dispatchers.Main).launch {
            try {
                (context.applicationContext as MessagesApplication).composer.onAlarm(id, deadline)
            } catch (error: Exception) {
                Log.e("DelayedMessageSender", "Delayed message processing failed", error)
            } finally {
                wakeLock.safeRelease()
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val ACTION_SEND = "com.anindra.messages.DELAYED_SEND"
        private const val EXTRA_ID = "conversation_id"
        private const val EXTRA_DEADLINE = "deadline"

        internal fun schedule(context: Context, id: Long, deadline: Long) {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            val operation = checkNotNull(pendingIntent(context, id, deadline, 0))
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            armScheduledAlarm(exactAllowed, exact = {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, operation)
            }, inexact = {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deadline, operation)
            })
        }

        internal fun isArmed(context: Context, id: Long, deadline: Long): Boolean =
            pendingIntent(context, id, deadline, PendingIntent.FLAG_NO_CREATE) != null

        internal fun cancel(context: Context, id: Long, deadline: Long) {
            val operation = pendingIntent(context, id, deadline, PendingIntent.FLAG_NO_CREATE) ?: return
            context.getSystemService(AlarmManager::class.java).cancel(operation)
            operation.cancel()
        }

        private fun pendingIntent(context: Context, id: Long, deadline: Long, flags: Int): PendingIntent? {
            val intent = Intent(context, DelayedMessageSender::class.java)
                .setPackage(context.packageName)
                .setAction(ACTION_SEND)
                .setData(Uri.parse("messages-delayed://send/$id/$deadline"))
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_DEADLINE, deadline)
            return PendingIntent.getBroadcast(context, 0, intent, flags or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
