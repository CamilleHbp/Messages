package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.provider.Telephony
import com.anindra.messages.data.Repository
import android.content.ContextWrapper
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class MmsFiltersProbe(private val marker: String) {
    fun run(test: Instrumentation) {
        val ctx = test.targetContext
        val dir = File(ctx.cacheDir, marker).apply { mkdirs() }
        val isolated = object : ContextWrapper(ctx) {
            override fun getDatabasePath(name: String) = File(dir, name)
            override fun getSharedPreferences(name: String, mode: Int) = ctx.getSharedPreferences(marker + name, mode)
        }
        val repo = Repository(isolated)
        val resolver = ctx.contentResolver
        val numbers = (1..3).map { "+1555" + marker.filter(Char::isDigit).takeLast(6) + it }
        val original = repo.settings.blockedKeywords
        val inserted = mutableListOf<Uri>()
        val result = runCatching {
            repo.blockNumber(numbers.first())
            repo.settings.blockedKeywords = original + marker
            numbers.forEachIndexed { index, number ->
                val row = requireNotNull(resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, ContentValues().apply {
                    put("m_type", 132); put("tr_id", marker); put("date", System.currentTimeMillis() / 1000)
                    put("read", 0)
                }))
                val uri = Uri.withAppendedPath(Telephony.Mms.CONTENT_URI, row.lastPathSegment)
                inserted += uri
                resolver.insert(Uri.withAppendedPath(uri, "addr"), ContentValues().apply {
                    put("type", 137); put("charset", 106); put("address", number)
                })
                resolver.insert(Uri.withAppendedPath(uri, "part"), ContentValues().apply {
                    put("ct", "image/png"); put("seq", 1)
                })
                if (index != 0) resolver.insert(Uri.withAppendedPath(uri, "part"), ContentValues().apply {
                    put("ct", "text/plain"); put("text", if (index == 1) marker.uppercase() else "hello")
                })
            }
            val candidates = repo.importDownloadedMms().map { it.address }.filter { it in numbers }
            check(candidates == listOf(numbers.last())) { "Notification candidates: $candidates" }
            check(repo.importDownloadedMms().none { it.address in numbers })
            val visible = runBlocking { repo.conversations().first() }.map { it.address }
            check(numbers[1] !in visible && numbers[2] in visible)
            SQLiteDatabase.openDatabase(isolated.getDatabasePath("messages.db").path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                inserted.forEachIndexed { i, uri ->
                    db.rawQuery("""SELECT c.blocked,c.unread_count,m.deleted_at,m.blocked_reason,m.media_uri
                        FROM messages m JOIN conversations c ON m.conversation_id=c.id
                        WHERE m.transport='mms' AND m.sys_id=?""", arrayOf(uri.lastPathSegment)).use { c ->
                        check(c.count == 1 && c.moveToFirst())
                        check(c.getInt(0) == (if (i == 0) 1 else 0))
                        check(c.getInt(1) == (if (i == 2) 1 else 0))
                        check((c.getLong(2) > 0) == (i == 1))
                        check((c.getString(3) == "blocked_keyword") == (i == 1))
                        check(c.getString(4).startsWith("content://mms/part/"))
                    }
                }
            }
        }
        inserted.forEach { resolver.delete(it, null, null) }
        repo.settings.blockedKeywords = original
        repo.unblockNumber(numbers.first())
        SQLiteDatabase.openDatabase(isolated.getDatabasePath("messages.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.setForeignKeyConstraintsEnabled(true)
            numbers.forEach {
                db.delete("conversations", "address=?", arrayOf(it))
                db.delete("participants", "normalized_destination=?", arrayOf(it))
            }
        }
        dir.deleteRecursively()
        test.finish(Activity.RESULT_OK, Bundle().apply { putString("filter", result.exceptionOrNull()?.toString() ?: "PASS") })
    }
}
