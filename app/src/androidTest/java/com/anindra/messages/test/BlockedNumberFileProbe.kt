package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.os.Bundle
import android.provider.MediaStore
import com.anindra.messages.MessagesApplication
import com.anindra.messages.data.BlockedListFile
import com.anindra.messages.data.BlockedNumberTransfer
import com.anindra.messages.data.Db
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class BlockedNumberFileProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        runOnMainSync {}
        val result = runCatching {
            val repo = (targetContext.applicationContext as MessagesApplication).repository
            val resolver = targetContext.contentResolver
            val digits = (System.currentTimeMillis() % 10_000_000L).toString().padStart(7, '0')
            val before = "+1415$digits"
            val imported = "+1212$digits"
            val formatted = "+1 (212) ${digits.take(3)}-${digits.drop(3)}"
            check(!repo.isNumberBlocked(before) && !repo.isNumberBlocked(imported))
            val database = Db(targetContext)
            val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "blocked-test-$digits.txt")
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            }))
            var chatId = -1L
            try {
                chatId = database.writableDatabase.insertOrThrow("conversations", null, ContentValues().apply {
                    put("address", formatted)
                    put("name", "Blocklist probe $digits")
                    put("snippet", "")
                    put("timestamp", 1)
                })
                repo.blockNumber(before)
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write("$formatted,$imported,$before".toByteArray()) }
                val entries = requireNotNull(resolver.openInputStream(uri)).use { BlockedNumberTransfer.read(it, false) }
                check(repo.importBlockedNumbers(entries) == 1)
                check(repo.importBlockedNumbers(entries) == 0)
                check(repo.isAddressBlocked(formatted) && repo.isAddressBlocked(imported))
                fun chatBlocked() = database.readableDatabase.rawQuery("SELECT blocked FROM conversations WHERE id=?", arrayOf(chatId.toString())).use {
                    check(it.moveToFirst())
                    it.getInt(0) == 1
                }
                check(chatBlocked())
                val stored = runBlocking { repo.blockedNumbers().first() }.map { it.number }
                val numbers = BlockedNumberTransfer.additions(emptyList(), stored, com.anindra.messages.data.PhoneNumberUtils.region())
                val json = BlockedListFile.requiresJson(numbers)
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(BlockedListFile.encode(numbers, json)) }
                val restored = requireNotNull(resolver.openInputStream(uri)).use { BlockedNumberTransfer.read(it, json) }
                check(restored.count { it == imported } == 1 && before in restored && formatted !in restored)
                repo.unblockNumber(formatted)
                check(!repo.isAddressBlocked(imported) && !chatBlocked() && repo.isAddressBlocked(before))
            } finally {
                repo.unblockNumber(imported)
                repo.unblockNumber(before)
                database.writableDatabase.delete("conversations", "id=?", arrayOf(chatId.toString()))
                database.close()
                resolver.delete(uri, null, null)
            }
        }
        finish(Activity.RESULT_OK, Bundle().apply {
            putString("blockedFileTest", result.exceptionOrNull()?.stackTraceToString() ?: "PASS")
        })
    }
}
