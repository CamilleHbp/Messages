package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.SystemClock
import com.anindra.messages.data.SimCards
import java.io.File

class NotificationActionsProbe : Instrumentation() {
    private lateinit var args: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    override fun onStart() {
        val marker = args.getString("marker")!!
        if (marker.startsWith("mmssenderror")) {
            MmsSendErrorProbe.run(this, marker, requireNotNull(args.getString("mid")).toLong())
            return
        }
        if (marker.startsWith("mmsfilter")) {
            MmsFiltersProbe(marker).run(this)
            return
        }
        if (marker.startsWith("portablephotos")) {
            PortablePhotosProbe(marker).run(this)
            return
        }
        if (marker.startsWith("mmsrecovery")) {
            IncomingMmsProbe(marker).run(this)
            return
        }
        val mode = args.getString("mode")!!
        val ready = File(targetContext.filesDir, "$marker-ready")
        val captured = File(targetContext.filesDir, "$marker-captured")
        val prefs = targetContext.getSharedPreferences("messages_settings", Context.MODE_PRIVATE)
        val key = "sim_subscription_id"
        val hadSim = prefs.contains(key)
        val oldSim = prefs.getInt(key, -1)
        val result = Bundle()
        val ok = runCatching {
            SimCards.setDebugOverride(true, true)
            prefs.edit().putInt(key, 7).commit()
            val manager = targetContext.getSystemService(NotificationManager::class.java)
            ready.writeText("ready")
            val dbFile = targetContext.getDatabasePath("messages.db")
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                val first = incoming(db, "$marker-first")
                val original = notification(manager, first.conversationId, "$marker-first")
                if (mode == "delete") {
                    val delete = original.actions.single { it.title.toString() == targetContext.getString(com.anindra.messages.R.string.notif_action_delete) }
                    captured.writeText("captured")
                    val second = incoming(db, "$marker-second")
                    notification(manager, second.conversationId, "$marker-second")
                    delete.actionIntent.send()
                    await("older action trashed the wrong message") {
                        deleted(db, first.id) || deleted(db, second.id)
                    }
                    check(deleted(db, first.id) && !deleted(db, second.id)) { "Delete did not trash only the displayed message" }
                    notification(manager, second.conversationId, "$marker-second")
                } else {
                    val reply = original.actions.single { !it.remoteInputs.isNullOrEmpty() }
                    fun send(body: String): Int {
                        val input = requireNotNull(reply.remoteInputs)
                        val fill = Intent()
                        RemoteInput.addResultsToIntent(input, fill, Bundle().apply { putCharSequence(input.first().resultKey, body) })
                        reply.actionIntent.send(targetContext, 0, fill)
                        var subId: Int? = null
                        await("inline reply did not reach Messages") {
                            subId = db.rawQuery("SELECT sub_id FROM messages WHERE body=? AND is_me=1", arrayOf(body)).use {
                                if (it.moveToFirst()) it.getInt(0) else null
                            }
                            subId != null
                        }
                        return subId!!
                    }
                    check(first.subscriptionId == 1) { "fixture expects emulator SIM 1, received ${first.subscriptionId}" }
                    check(send("$marker-reply") == first.subscriptionId) { "reply used the global SIM instead of the receiving SIM" }
                    db.execSQL("UPDATE conversations SET preferred_reply_sim=7 WHERE id=?", arrayOf(first.conversationId))
                    prefs.edit().putInt(key, 1).commit()
                    check(send("$marker-preferred") == 7) { "inline reply ignored the chat's explicit SIM choice" }
                }
            }
        }
        try {
            if (hadSim) prefs.edit().putInt(key, oldSim).commit() else prefs.edit().remove(key).commit()
            SimCards.setDebugOverride(false, true)
            ready.delete()
            captured.delete()
        } finally {
            result.putString("result", ok.exceptionOrNull()?.toString() ?: "PASS")
            finish(if (ok.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
        }
    }

    private data class Incoming(val id: Long, val conversationId: Long, val subscriptionId: Int)

    private fun incoming(db: SQLiteDatabase, body: String): Incoming {
        var row: Incoming? = null
        await("missing emulator SMS $body") {
            row = db.rawQuery("SELECT id,conversation_id,sub_id FROM messages WHERE body=? AND is_me=0", arrayOf(body)).use {
                if (it.moveToFirst()) Incoming(it.getLong(0), it.getLong(1), it.getInt(2)) else null
            }
            row != null
        }
        return row!!
    }

    private fun deleted(db: SQLiteDatabase, id: Long): Boolean =
        db.rawQuery("SELECT deleted_at FROM messages WHERE id=?", arrayOf(id.toString())).use {
            it.moveToFirst() && it.getLong(0) > 0
        }

    private fun notification(manager: NotificationManager, conversationId: Long, body: String): Notification {
        var found: Notification? = null
        await("missing notification for $body") {
            found = manager.activeNotifications.firstOrNull {
                it.id == conversationId.toInt() && it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == body
            }?.notification
            found != null
        }
        return found!!
    }

    private fun await(error: String, ready: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30_000L
        while (!ready()) {
            check(SystemClock.elapsedRealtime() < deadline) { error }
            SystemClock.sleep(150)
        }
    }
}
