package com.anindra.messages.test

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import com.anindra.messages.AppViewModel
import com.anindra.messages.data.BlockedListFile

class KeywordTransferProbe : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        runOnMainSync {}
        val result = runCatching {
            val vm = AppViewModel(targetContext.applicationContext as Application)
            val resolver = targetContext.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val originals = vm.settings.blockedKeywords
            val created = mutableListOf<Uri>()
            try {
                for (json in listOf(false, true)) {
                    val fixture = if (json) """["LOCAL", "Sale, today", "sale, today"]""" else " LOCAL,Winning prize,WINNING PRIZE, ,café"
                    val uri = requireNotNull(resolver.insert(collection, ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, "keyword-test-${System.nanoTime()}.${if (json) "json" else "txt"}")
                        put(MediaStore.Downloads.MIME_TYPE, if (json) "application/json" else "text/plain")
                    }))
                    created += uri
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(fixture.toByteArray()) }
                    val entries = requireNotNull(resolver.openInputStream(uri)).use { BlockedListFile.read(it, json) }
                    vm.settings.blockedKeywords = setOf("local")
                    val added = vm.importBlockedKeywords(entries)
                    check(added == if (json) 1 else 2)
                    check(vm.importBlockedKeywords(entries) == 0)
                    val persisted = vm.settings.blockedKeywords
                    check(persisted == if (json) setOf("local", "Sale, today") else setOf("local", "Winning prize", "café"))
                    check(BlockedListFile.requiresJson(persisted) == json)
                    val export = BlockedListFile.encode(persisted, json)
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(export) }
                    val output = requireNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
                    if (json) check(BlockedListFile.read(output.inputStream(), true).toSet() == persisted)
                    else check(output.toString(Charsets.UTF_8) == "Winning prize,café,local")
                }
            } finally {
                vm.settings.blockedKeywords = originals
                created.forEach { resolver.delete(it, null, null) }
            }
        }
        finish(Activity.RESULT_OK, Bundle().apply {
            putString("keywordTest", result.exceptionOrNull()?.stackTraceToString() ?: "PASS")
        })
    }
}
