package com.anindra.messages.test

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Telephony
import androidx.core.content.FileProvider
import com.anindra.messages.data.Db
import com.anindra.messages.data.ImportMode
import com.anindra.messages.data.Repository
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PortablePhotosProbe(private val marker: String) {
    private class Sandbox(base: Context, private val dir: File) : ContextWrapper(base) {
        override fun getDatabasePath(name: String) = File(dir, "db/$name").also { it.parentFile?.mkdirs() }
        override fun getFilesDir() = File(dir, "files").apply { mkdirs() }
        override fun getCacheDir() = File(dir, "cache").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int) =
            baseContext.getSharedPreferences(dir.name + name, mode)
    }

    fun run(instrumentation: Instrumentation) {
        val ctx = instrumentation.targetContext
        val root = File(ctx.filesDir, "mms-import/$marker").apply { mkdirs() }
        val backups = mutableListOf<Uri>()
        var pdu: Uri? = null
        val outcome = runCatching {
            val src = Sandbox(ctx, File(root, "$marker-src"))
            val content = listOf(240, 260).map { side ->
                val random = java.util.Random(side.toLong())
                val pixels = IntArray(side * side) { random.nextInt() or 0xff000000.toInt() }
                val picture = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
                ByteArrayOutputStream().use { out ->
                    check(picture.compress(Bitmap.CompressFormat.PNG, 100, out))
                    picture.recycle()
                    out.toByteArray()
                }
            }
            val rich = marker.startsWith("portable-rich")
            val audio = ctx.resources.openRawResource(com.anindra.messages.R.raw.silent).use { it.readBytes() }
            val video = instrumentation.context.assets.open("backup-video.mp4").use { it.readBytes() }
            val card = com.anindra.messages.data.ContactCard("Zoé", listOf("+12025550000"))
            val source = Repository(src)
            val resolver = ctx.contentResolver
            val row = requireNotNull(resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, ContentValues().apply {
                put("m_type", 132); put("tr_id", marker); put("date", System.currentTimeMillis() / 1000)
            }))
            pdu = row
            val id = ContentUris.parseId(row)
            val ids = content.mapIndexed { pos, bytes ->
                val part = requireNotNull(resolver.insert(Uri.parse("content://mms/$id/part"), ContentValues().apply {
                    put("ct", "image/png"); put("seq", pos)
                }))
                resolver.openOutputStream(part)!!.use { it.write(bytes) }
                ContentUris.parseId(part)
            }
            fun addPart(mime: String, data: ByteArray, inline: Boolean = false): Uri {
                val part = requireNotNull(resolver.insert(Uri.parse("content://mms/$id/part"), ContentValues().apply {
                    put("ct", mime)
                    if (inline) put("text", data.toString(Charsets.UTF_8))
                }))
                if (!inline) resolver.openOutputStream(part)!!.use { it.write(data) }
                return part
            }
            val audioUri = if (rich) addPart("audio/wav", audio) else null
            val videoUri = if (rich) addPart("video/mp4", video) else null
            val cardUri = if (rich) addPart("text/x-vcard", card.encode().toByteArray(), inline = true) else null
            Db(src).use { helper ->
                val db = helper.writableDatabase
                db.execSQL("INSERT INTO conversations(id,address,name) VALUES(1,'+12025550174',?)", arrayOf(marker))
                db.execSQL("INSERT INTO conversations(id,address,name,group_title) VALUES(2,'+12025550174',?,'Circle')", arrayOf(marker))
                val hasGroupMode = db.rawQuery("SELECT * FROM conversations LIMIT 0", null).use { it.getColumnIndex("group_mms") >= 0 }
                if (hasGroupMode) db.execSQL("UPDATE conversations SET group_mms=1 WHERE id=2")
                db.execSQL("INSERT INTO conversation_recipients VALUES(1,'+12025550174'),(2,'+12025550174'),(2,'+12025550176')")
                db.execSQL("INSERT INTO messages(id,conversation_id,body,timestamp,is_me,status,media_type,media_uri,transport,sys_id,photo_part_ids) VALUES(1,1,?,1001,0,'received','image',?,'mms',?,?)",
                    arrayOf(marker, "content://mms/part/${ids.first()}", id, ids.joinToString(",")))
                if (rich) {
                    db.execSQL("UPDATE messages SET audio_part_ids=?, rich_parts=? WHERE id=1",
                        arrayOf(ContentUris.parseId(requireNotNull(audioUri)).toString(), "video|$videoUri\ncontact|$cardUri"))
                }
            }
            val files = MediaStore.Files.getContentUri("external")
            for (pin in listOf(null, "1234")) {
                val result = if (pin == null) source.backupDatabaseUnencrypted(src) else source.backupDatabase(src, pin)
                check(result is Repository.ExportResult.Success) { "backup failed: $result" }
                val mediaId = resolver.query(files, arrayOf("_id"), "_display_name=?", arrayOf(result.fileName), null)!!.use {
                    check(it.moveToFirst()) { "Backup file missing from MediaStore: ${result.fileName}" }; it.getLong(0)
                }
                backups += ContentUris.withAppendedId(files, mediaId)
            }
            resolver.delete(row, null, null)
            pdu = null
            val restoredGroups = mutableListOf<Pair<ImportMode,List<Pair<Int, Int>>>>()
            for ((n, backup) in (backups + backups.first()).withIndex()) {
                val dst = Sandbox(ctx, File(root, "$marker-dst$n"))
                if (n == 2) {
                    val origin = src.getSharedPreferences("photo_backup_origin", Context.MODE_PRIVATE).getString("id", null)
                    dst.getSharedPreferences("photo_backup_origin", Context.MODE_PRIVATE).edit().putString("id", origin).commit()
                }
                val repo = Repository(dst)
                Db(dst).use { it.writableDatabase }
                val mode = if (n == 1) ImportMode.MERGE else ImportMode.REPLACE
                val result = repo.importDatabase(dst, backup, if (n == 1) "1234" else null, mode)
                check(result is Repository.ImportResult.Success) { "restore failed: $result" }
                if (n == 2) repo.pruneMessagesMissingFromProvider()
                val msg = runBlocking { repo.messageByIdSuspend(1) }!!
                check(msg.body == marker && msg.photoUris.size == 2) { "restored message missing caption or ordered photos" }
                for ((i, uri) in msg.photoUris.withIndex()) {
                    val bytes = runCatching { resolver.openInputStream(Uri.parse(uri))!!.use { it.readBytes() } }.getOrNull()
                    check(bytes != null && bytes.contentEquals(content[i])) { "missing or changed restored photo ${i + 1} ($mode)" }
                }
                check(msg.audioPartIds.isEmpty()) { "Foreign audio references retained" }
                if (rich) {
                    val restored = msg.richParts.associate { it.kind to Uri.parse(it.uri) }
                    check(restored.keys == setOf("video", "audio", "contact")) { "Missing restored attachments ($mode): ${restored.keys}" }
                    for ((kind, original) in listOf("video" to video, "audio" to audio)) {
                        val uri = restored.getValue(kind)
                        check(uri.authority == "${ctx.packageName}.fileprovider")
                        check(resolver.openInputStream(uri)!!.use { it.readBytes() }.contentEquals(original))
                        android.media.MediaPlayer().apply {
                            try { setDataSource(ctx, uri); prepare(); check(duration > 0); start() } finally { release() }
                        }
                    }
                    val cards = resolver.openInputStream(restored.getValue("contact"))!!.bufferedReader().use {
                        com.anindra.messages.data.ContactCard.parse(it.readText())
                    }
                    check(cards.single() == card) { "Restored card differs: $cards" }
                    if (mode == ImportMode.MERGE) {
                        val repeat = repo.importDatabase(dst, backup, "1234", mode)
                        check(repeat is Repository.ImportResult.Success && repeat.merged == 0) { "Repeat merged duplicate: $repeat" }
                    }
                }
                Db(dst).use { helper ->
                    val groups = helper.readableDatabase.rawQuery(
                        """SELECT c.group_mms, COUNT(r.address) FROM conversations c
                           JOIN conversation_recipients r ON r.conversation_id=c.id
                           WHERE c.name=? GROUP BY c.id ORDER BY COUNT(r.address)""", arrayOf(marker))
                    groups.use {
                        val members = buildList { while (it.moveToNext()) add(it.getInt(0) to it.getInt(1)) }
                        restoredGroups += mode to members
                    }
                }
            }

            if (rich) {
                val corrupt = File(root, "missing-audio.sqlite")
                resolver.openInputStream(backups.first())!!.use { input -> corrupt.outputStream().use { input.copyTo(it) } }
                android.database.sqlite.SQLiteDatabase.openDatabase(corrupt.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use {
                    it.execSQL("DELETE FROM backup_photos WHERE kind='audio'")
                }
                val existing = Sandbox(ctx, File(root, "$marker-dst0"))
                val existingRepo = Repository(existing)
                val brokenUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", corrupt)
                check(existingRepo.importDatabase(existing, brokenUri, null, ImportMode.REPLACE) is Repository.ImportResult.Error)
                check(runBlocking { existingRepo.messageByIdSuspend(1) }?.richParts?.size == 3)
                val legacy = File(root, "old-photo-format.sqlite")
                resolver.openInputStream(backups.first())!!.use { input -> legacy.outputStream().use { input.copyTo(it) } }
                android.database.sqlite.SQLiteDatabase.openDatabase(legacy.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
                    db.execSQL("DELETE FROM backup_photo_chunks WHERE position>=2")
                    db.execSQL("ALTER TABLE backup_photos RENAME TO new_parts")
                    db.execSQL("CREATE TABLE backup_photos AS SELECT message_id,position,mime,digest FROM new_parts WHERE kind='image'")
                    db.execSQL("DROP TABLE new_parts")
                }
                val dst = Sandbox(ctx, File(root, "$marker-legacy"))
                val repo = Repository(dst)
                Db(dst).use { it.writableDatabase }
                val legacyUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", legacy)
                val result = repo.importDatabase(dst, legacyUri, null, ImportMode.REPLACE)
                check(result is Repository.ImportResult.Success) { "Legacy photo backup failed: $result" }
                val msg = runBlocking { repo.messageByIdSuspend(1) }!!
                check(msg.photoUris.size == 2 && msg.richParts.isEmpty() && msg.audioPartIds.isEmpty()) {
                    "Legacy photo-only backup kept foreign attachment references"
                }
            }

            val external = File(root, "photos.zip")
            ZipOutputStream(external.outputStream()).use { zip ->
                fun entry(name: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                }
                entry("messages.ndjson", """{"m_type":132,"msg_box":1,"address":"5550175","date":1001,"__parts":[{"ct":"image/png","_data":"two","seq":2},{"ct":"image/png","_data":"one","seq":1}]}""".toByteArray())
                entry("data/one", content[0]); entry("data/two", content[1])
            }
            val dst = Sandbox(ctx, File(root, "$marker-external"))
            val repo = Repository(dst)
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", external)
            val result = repo.importSmsIeFrom(dst, uri, ImportMode.MERGE)
            check(result is Repository.ImportResult.Success) { "external import failed: $result" }
            val photos = runBlocking { repo.messageByIdSuspend(1) }!!.photoUris
            check(photos.size == 2 && photos.indices.all { i ->
                resolver.openInputStream(Uri.parse(photos[i]))!!.use { it.readBytes() }.contentEquals(content[i])
            }) { "external import lost ordered photos" }
            for ((mode, groups) in restoredGroups) {
                check(groups == listOf(0 to 1, 1 to 2)) { "Photos passed. Restored conversations ($mode): $groups" }
            }
        }
        pdu?.let { ctx.contentResolver.delete(it, null, null) }
        backups.forEach { ctx.contentResolver.delete(it, null, null) }
        root.deleteRecursively()
        instrumentation.finish(Activity.RESULT_OK, Bundle().apply {
            putString("outcomes", outcome.exceptionOrNull()?.stackTraceToString() ?: "passed")
        })
    }
}
