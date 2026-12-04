package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.os.SystemClock
import android.telephony.SmsManager
import com.anindra.messages.MessagesApplication
import com.anindra.messages.mms.transport.SystemMmsTransport
import com.anindra.messages.sms.SmsStatusReceiver

internal object MmsSendErrorProbe {
    fun run(test: Instrumentation, marker: String, id: Long) {
        val ctx = test.targetContext
        val prefs = ctx.getSharedPreferences("mms_pending_sends", Context.MODE_PRIVATE)
        val result = runCatching {
            val app = ctx.applicationContext as MessagesApplication
            test.runOnMainSync {
                if (runCatching { app.repository }.isFailure) test.callApplicationOnCreate(app)
            }
            check(prefs.edit().putLong(marker, id).commit())
            val intent = Intent(ctx, SmsStatusReceiver::class.java).setAction(SystemMmsTransport.ACTION_SEND_SENT)
                .putExtra(SystemMmsTransport.EXTRA_TRANSACTION_ID, marker)
                .putExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 403)
            PendingIntent.getBroadcast(ctx, marker.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
                .send(SmsManager.MMS_ERROR_HTTP_FAILURE)
            SQLiteDatabase.openDatabase(ctx.getDatabasePath("messages.db").path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val deadline = SystemClock.elapsedRealtime() + 10000
                while (true) {
                    val state = db.rawQuery("SELECT status,sms_error FROM messages WHERE id=?", arrayOf(id.toString())).use {
                        check(it.moveToFirst()); it.getString(0) to it.getInt(1)
                    }
                    if (state.first == "failed") {
                        check(state.second == SmsManager.MMS_ERROR_HTTP_FAILURE) { "Android error lost: $state" }
                        break
                    }
                    check(SystemClock.elapsedRealtime() < deadline) { "callback did not settle the message: $state" }
                    SystemClock.sleep(50)
                }
                check(db.rawQuery("SELECT mms_http_status FROM messages WHERE id=?", arrayOf(id.toString())).use {
                    it.moveToFirst() && it.getInt(0) == 403
                }) { "HTTP status was lost" }
            }
        }
        prefs.edit().remove(marker).commit()
        test.finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("sendError", result.exceptionOrNull()?.toString() ?: "PASS")
        })
    }
}
