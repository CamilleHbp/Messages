package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telephony.SmsManager
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class IncomingMmsProbe(private val marker: String) {
    fun run(instrumentation: Instrumentation) {
        val ctx = instrumentation.targetContext
        if (marker.endsWith("-cleanup")) {
            ctx.contentResolver.delete(Telephony.Mms.CONTENT_URI, "tr_id=?", arrayOf(marker.removeSuffix("-cleanup")))
            instrumentation.finish(Activity.RESULT_OK, Bundle())
            return
        }
        val failures = mutableListOf<String>()
        val manualId = runCatching {
            for ((label, bytes, retain) in listOf(
                Triple("transient", status(0xc2), true),
                Triple("unreadable", byteArrayOf(0x01), true),
                Triple("permanent", status(0xe2), false)
            )) {
                val uri = seed(ctx, label)
                try {
                    complete(ctx, uri, bytes, Activity.RESULT_OK)
                    if (exists(ctx, uri) != retain) failures += label
                } finally {
                    ctx.contentResolver.delete(uri, null, null)
                }
            }
            val recovered = seed(ctx, "complete")
            val parts = Uri.withAppendedPath(recovered, "part")
            val addresses = Uri.withAppendedPath(recovered, "addr")
            try {
                ctx.contentResolver.insert(parts, ContentValues().apply {
                    put("ct", "text/plain"); put("text", "partial")
                })
                ctx.contentResolver.insert(addresses, ContentValues().apply {
                    put("type", 137); put("charset", 106); put("address", "insert-address-token")
                })
                val data = byteArrayOf(0x8c.toByte(), 0x84.toByte(), 0x8d.toByte(), 0x92.toByte(),
                    0x85.toByte(), 1, 1, 0x98.toByte()) + marker.toByteArray() +
                    byteArrayOf(0, 0x84.toByte(), 1, 0xb3.toByte(), 1, 1, 1, 0x83.toByte(), 120)
                repeat(2) { complete(ctx, recovered, data, Activity.RESULT_OK) }
                if (values(ctx, recovered, "m_type") != listOf("132") ||
                    values(ctx, parts, "text") != listOf("x") ||
                    values(ctx, addresses, "address") != listOf("insert-address-token")) {
                    failures += "partial transfer or duplicate callback"
                }
            } finally {
                ctx.contentResolver.delete(recovered, null, null)
            }
            val uri = seed(ctx, "manual")
            complete(ctx, uri, byteArrayOf(), SmsManager.MMS_ERROR_UNSPECIFIED)
            uri.lastPathSegment
        }.onFailure { failures += it.toString() }.getOrNull()
        instrumentation.finish(Activity.RESULT_OK, Bundle().apply {
            putString("outcomes", failures.joinToString(",").ifEmpty { "passed" })
            putString("manual", manualId)
        })
    }

    private fun status(code: Int) = byteArrayOf(0x8c.toByte(), 0x84.toByte(), 0x8d.toByte(),
        0x92.toByte(), 0x99.toByte(), code.toByte())

    private fun seed(ctx: Context, label: String): Uri {
        val uri = requireNotNull(ctx.contentResolver.insert(Telephony.Mms.Inbox.CONTENT_URI, ContentValues().apply {
            put("m_type", 130)
            put("ct_l", "http://127.0.0.1/$marker/$label")
            put("tr_id", marker)
            put("date", System.currentTimeMillis() / 1000)
        }))
        return Uri.withAppendedPath(Telephony.Mms.CONTENT_URI, uri.lastPathSegment)
    }

    private fun values(ctx: Context, uri: Uri, column: String): List<String> =
        ctx.contentResolver.query(uri, arrayOf(column), null, null, null)!!.use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    private fun exists(ctx: Context, uri: Uri) =
        ctx.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.moveToFirst() } == true

    private fun complete(ctx: Context, uri: Uri, bytes: ByteArray, resultCode: Int) {
        File(ctx.cacheDir, "mms-recv-${uri.lastPathSegment}.dat").writeBytes(bytes)
        val intent = Intent("com.anindra.messages.MMS_DOWNLOAD_COMPLETE")
            .setClassName(ctx, "com.anindra.messages.sms.MmsDownloadReceiver")
            .putExtra("mms_uri", uri.toString())
        val finished = CountDownLatch(1)
        ctx.sendOrderedBroadcast(intent, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = finished.countDown()
        }, Handler(Looper.getMainLooper()), resultCode, null, null)
        check(finished.await(12, TimeUnit.SECONDS)) { "MMS download callback timed out" }
    }
}
