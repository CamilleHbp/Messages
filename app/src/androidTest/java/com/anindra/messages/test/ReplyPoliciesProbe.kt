package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.telephony.SmsManager
import com.anindra.messages.MessagesApplication
import com.anindra.messages.sms.SmsSender
import com.anindra.messages.data.Repository
import kotlinx.coroutines.runBlocking

class ReplyPoliciesProbe : Instrumentation() {
    private lateinit var args: Bundle

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        args = arguments
        start()
    }

    override fun onStart() {
        runOnMainSync {}
        val failure = runCatching {
            val repo = (targetContext.applicationContext as MessagesApplication).repository
            val address = requireNotNull(args.getString("number"))
            check(repo.conversationIdForAddress(address) == null)
            val id = repo.getOrCreateConversation(address)
            try {
                when (args.getString("mode")) {
                    "archive" -> archive(repo, id, address)
                    "transport" -> transport(repo, id, address)
                    "button" -> composer(id, address)
                    else -> error("Unknown mode")
                }
            } finally { repo.deleteConversationSuspend(id) }
        }.exceptionOrNull()
        finish(Activity.RESULT_OK, Bundle().apply {
            putString("replyPolicyTest", failure?.stackTraceToString() ?: "PASS")
        })
    }

    private fun withPreference(key: String, block: ((Boolean) -> Unit) -> Unit) {
        val prefs = targetContext.getSharedPreferences("messages_settings", Context.MODE_PRIVATE)
        val old = prefs.all[key] as Boolean?
        try { block { prefs.edit().putBoolean(key, it).commit() } }
        finally {
            val editor = prefs.edit()
            if (old == null) editor.remove(key) else editor.putBoolean(key, old)
            editor.commit()
        }
    }

    private fun archive(repo: Repository, id: Long, address: String) = withPreference("return_archived_on_reply") { enable ->
        fun archived() = runBlocking { requireNotNull(repo.conversationByIdSuspend(id)).archived }
        enable(false)
        repo.setArchivedSuspend(id, true)
        repo.receiveMessage(address, "Keep archived")
        check(archived()) { "Default SMS behavior changed" }
        enable(true)
        repo.receiveMessage(address, "Return on reply")
        check(!archived()) { "Live SMS did not return the archived chat" }
        repo.setArchivedSuspend(id, true)
        val resolver = targetContext.contentResolver
        val rows = mutableListOf<Uri>()
        fun fileMms(seconds: Long, caption: String) {
            val uri = requireNotNull(resolver.insert(Uri.parse("content://mms/inbox"), ContentValues().apply {
                put("date", seconds); put("m_type", 132); put("read", 0)
            }))
            rows += uri
            val base = "content://mms/${uri.lastPathSegment}"
            requireNotNull(resolver.insert(Uri.parse("$base/addr"), ContentValues().apply {
                put("address", address); put("type", 137); put("charset", 106)
            }))
            requireNotNull(resolver.insert(Uri.parse("$base/part"), ContentValues().apply {
                put("ct", "text/plain"); put("text", caption); put("chset", 106)
            }))
            check(repo.importDownloadedMms().any { it.conversationId == id && it.body == caption })
        }
        try {
            fileMms(System.currentTimeMillis() / 1000 - 3600, "Historical MMS")
            check(archived()) { "Provider history reopened the chat" }
            fileMms(System.currentTimeMillis() / 1000, "Current MMS")
            check(!archived()) { "New provider MMS did not return the chat" }
            repo.setArchivedSuspend(id, true)
            repo.importDownloadedMms()
            check(archived()) { "Re-reading an existing MMS reopened the chat" }
        } finally { rows.forEach { resolver.delete(it, null, null) } }
    }

    private fun composer(id: Long, address: String) = withPreference("long_text_mms") { enable ->
        enable(true)
        targetContext.startActivity(android.content.Intent(targetContext, com.anindra.messages.MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("open_conversation_address", address)
            .putExtra("notification_conversation_id", id))
        fun awaitNode(description: String, accepts: (android.view.accessibility.AccessibilityNodeInfo) -> Boolean):
                android.view.accessibility.AccessibilityNodeInfo {
            fun find(node: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? {
                node ?: return null
                if (accepts(node)) return node
                for (i in 0 until node.childCount) find(node.getChild(i))?.let { return it }
                return null
            }
            val until = android.os.SystemClock.elapsedRealtime() + 60_000
            do {
                find(uiAutomation.rootInActiveWindow)?.let { return it }
                android.os.SystemClock.sleep(200)
            } while (android.os.SystemClock.elapsedRealtime() < until)
            error("Missing $description")
        }
        fun draft(value: String) {
            val field = awaitNode("message composer") { it.isEditable }
            val args = Bundle().apply {
                putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            check(field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args))
        }
        draft("a".repeat(200))
        awaitNode("visible MMS send label") { it.text?.toString() == "MMS" }
        awaitNode("accessible MMS send button") { it.contentDescription?.toString() == targetContext.getString(com.anindra.messages.R.string.send_as_mms) }
        draft("ok")
        awaitNode("SMS send button") { it.contentDescription?.toString() == targetContext.getString(com.anindra.messages.R.string.icon_send) }
    }

    private fun transport(repo: Repository, id: Long, address: String) = withPreference("long_text_mms") { enable ->
        val long = "été à Paris ".repeat(24).trim()
        val unicode = "📸".repeat(75)
        check(SmsManager.getDefault().divideMessage(long).size > 1)
        fun stored(chat: Long, body: String, expected: String) = requireNotNull(repo.sendText(chat, body)).also {
            check(it.transport == expected && it.body == body) { "Expected $expected, stored ${it.transport}" }
        }
        enable(false)
        stored(id, long, "sms")
        enable(true)
        stored(id, "court", "sms")
        val mms = stored(id, long, "mms")
        check(runBlocking { repo.mmsRecipientsForSend(mms) } == listOf(address))
        // The modem on the disposable emulator has no carrier. Check the actual outbox parts.
        runBlocking { SmsSender.sendGroupMms(targetContext, repo, mms) }
        val resolver = targetContext.contentResolver
        val providerId = android.database.sqlite.SQLiteDatabase.openDatabase(
            targetContext.getDatabasePath("messages.db").path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        ).use { db ->
            db.rawQuery("SELECT sys_id FROM messages WHERE id=?", arrayOf(mms.id.toString())).use {
                check(it.moveToFirst()); it.getLong(0)
            }
        }
        check(providerId > 0) { "Android did not create an outgoing MMS" }
        val text = resolver.query(Uri.parse("content://mms/$providerId/part"), arrayOf("ct", "text"),
            null, null, null)?.use { rows -> buildList {
                while (rows.moveToNext()) if (rows.getString(0) == "text/plain") add(rows.getString(1))
            } }
        check(text == listOf(long.toByteArray().toString(Charsets.ISO_8859_1))) { "MMS lost its accented text" }
        val peers = resolver.query(Uri.parse("content://mms/$providerId/addr"), arrayOf("type","address"),
            null, null, null)?.use { rows -> buildList {
                while (rows.moveToNext()) if (rows.getInt(0) == 151) add(rows.getString(1))
            } }
        check(peers == listOf(address)) { "Unexpected recipients in the MMS outbox: $peers" }
        stored(id, unicode, "mms")
        val scheduled = repo.addScheduledMessage(address, long, System.currentTimeMillis() + 120000, id, -1)
        val claimed = requireNotNull(runBlocking { repo.claimScheduledMessage(scheduled) }).second
        check(claimed.transport == "mms" && claimed.body == long)
        val group = repo.createGroupFrom(id, listOf("+15550000091"))
        try {
            stored(group, long, "sms")
            repo.setGroupMms(group, true)
            stored(group, "court", "mms")
        } finally { repo.deleteConversationSuspend(group) }
    }
}
