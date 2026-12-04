package com.anindra.messages.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

/** The two attachment tables exist only in the exported SQLite snapshot. */
internal object BackupPhotos {
    private const val CHUNK_BYTES = 64 * 1024

    fun embed(context: Context, snapshot: File) {
        SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.disableWriteAheadLogging()
            transaction(db) {
                db.execSQL("CREATE TABLE backup_photos(message_id INTEGER, position INTEGER, mime TEXT NOT NULL, digest TEXT NOT NULL, PRIMARY KEY(message_id,position))")
                db.execSQL("CREATE TABLE backup_photo_chunks(message_id INTEGER, position INTEGER, chunk INTEGER, bytes BLOB NOT NULL, PRIMARY KEY(message_id,position,chunk))")
                db.execSQL("CREATE TABLE backup_photo_origin(installation TEXT NOT NULL)")
                db.execSQL("INSERT INTO backup_photo_origin VALUES(?)", arrayOf(installation(context)))
                db.rawQuery("SELECT id,media_uri,photo_part_ids,photo_uris FROM messages WHERE media_type='image'", null).use { rows ->
                    while (rows.moveToNext()) {
                        val id = rows.getLong(0)
                        val message = Message(id, 0, "", 0, false, "", "image", rows.getString(1).orEmpty(),
                            imagePartIds = rows.getString(2).orEmpty().split(',').mapNotNull(String::toLongOrNull),
                            storedPhotoUris = PhotoUris.decode(rows.getString(3)))
                        message.photoUris.forEachIndexed { index, value ->
                            val uri = Uri.parse(value)
                            if (uri.scheme != "content") throw IOException("Unreadable photo in message $id")
                            val mime = context.contentResolver.getType(uri) ?: MmsSupport.defaultAttachmentMime(null, value)
                            val digest = MessageDigest.getInstance("SHA-256")
                            val stream = sourceStream(context, uri)
                                ?: throw IOException("Cannot read photo ${index + 1} in message $id")
                            stream.use { input ->
                                val buffer = ByteArray(CHUNK_BYTES)
                                var seq = 0
                                while (true) {
                                    val length = input.read(buffer)
                                    if (length < 0) break
                                    if (length == 0) continue
                                    digest.update(buffer, 0, length)
                                    db.execSQL("INSERT INTO backup_photo_chunks VALUES(?,?,?,?)", arrayOf(
                                        id, index, seq++, if (length == buffer.size) buffer else buffer.copyOf(length)
                                    ))
                                }
                                if (seq == 0) throw IOException("Empty photo ${index + 1} in message $id")
                            }
                            db.execSQL("INSERT INTO backup_photos VALUES(?,?,?,?)", arrayOf(id, index, mime, hex(digest.digest())))
                        }
                    }
                }
            }
        }
    }

    private fun sourceStream(context: Context, uri: Uri): InputStream? = try {
        context.contentResolver.openInputStream(uri)
    } catch (missing: java.io.FileNotFoundException) {
        // Older sms-ie imports used the cache-provider path for files written to files/mms-import.
        val segments = uri.pathSegments
        if (uri.authority != "${context.packageName}.fileprovider" || segments.size != 2 ||
            segments.first() != "mms" || !segments.last().matches(Regex("[0-9]+_[A-Za-z0-9._-]+"))) throw missing
        File(context.filesDir, "mms-import/${segments.last()}").inputStream()
    }

    fun unpack(context: Context, staged: File) {
        SQLiteDatabase.openDatabase(staged.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            if (!db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='backup_photos'", null)
                    .use { it.moveToFirst() }) return
            db.disableWriteAheadLogging()
            val sameInstallation = db.rawQuery("SELECT installation FROM backup_photo_origin", null)
                .use { it.moveToFirst() && it.getString(0) == installation(context) }
            val liveMmsIds by lazy {
                runCatching {
                    context.contentResolver.query(android.provider.Telephony.Mms.CONTENT_URI, arrayOf("_id"), null, null, null)?.use { cursor ->
                        buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
                    }.orEmpty()
                }.getOrDefault(emptySet())
            }
            transaction(db) {
                db.rawQuery("SELECT id,sys_id FROM messages WHERE id IN (SELECT message_id FROM backup_photos)", null).use { messages ->
                    while (messages.moveToNext()) {
                        val id = messages.getLong(0)
                        val uris = mutableListOf<String>()
                        db.rawQuery("SELECT position,mime,digest FROM backup_photos WHERE message_id=? ORDER BY position",
                            arrayOf(id.toString())).use { photos ->
                            while (photos.moveToNext()) {
                                val position = photos.getInt(0)
                                if (position != uris.size) throw IOException("Missing photo in backup message $id")
                                uris += store(context, photos.getString(1), photos.getString(2)) { sink ->
                                    db.rawQuery("SELECT chunk,bytes FROM backup_photo_chunks WHERE message_id=? AND position=? ORDER BY chunk",
                                        arrayOf(id.toString(), position.toString())).use { chunks ->
                                        var expected = 0
                                        while (chunks.moveToNext()) {
                                            if (chunks.getInt(0) != expected++) throw IOException("Missing photo data")
                                            sink.write(chunks.getBlob(1))
                                        }
                                    }
                                }
                            }
                        }
                        db.execSQL("UPDATE messages SET photo_uris=?, media_uri=?, photo_part_ids=NULL WHERE id=?",
                            arrayOf(PhotoUris.encode(uris), uris.first(), id))
                        if (!sameInstallation || messages.getLong(1) > 0 && messages.getLong(1) !in liveMmsIds) {
                            db.execSQL("UPDATE messages SET sys_id=0,audio_part_ids=NULL WHERE id=?", arrayOf(id))
                            db.execSQL("DELETE FROM message_provider_ids WHERE message_id=?", arrayOf(id))
                        }
                    }
                }
                val hasRichParts = db.rawQuery("PRAGMA table_info(messages)", null).use { cursor ->
                    val name = cursor.getColumnIndexOrThrow("name")
                    generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.any { it == "rich_parts" }
                }
                if (!sameInstallation && hasRichParts) {
                    db.execSQL("DELETE FROM message_provider_ids WHERE message_id IN (SELECT id FROM messages WHERE rich_parts!='')")
                    db.execSQL("UPDATE messages SET rich_parts=NULL,sys_id=0,media_uri=CASE WHEN media_type IN ('contact','video') THEN '' ELSE media_uri END WHERE rich_parts!=''")
                }
                if (!sameInstallation) {
                    db.execSQL("DELETE FROM message_provider_ids WHERE message_id IN (SELECT id FROM messages WHERE audio_part_ids!='')")
                    db.execSQL("UPDATE messages SET audio_part_ids=NULL,sys_id=0 WHERE audio_part_ids!=''")
                }
                db.execSQL("DROP TABLE backup_photo_chunks")
                db.execSQL("DROP TABLE backup_photos")
                db.execSQL("DROP TABLE backup_photo_origin")
            }
            db.execSQL("VACUUM")
        }
    }

    fun saveImported(context: Context, mime: String, input: InputStream): String =
        store(context, mime, null) { sink -> input.copyTo(sink) }

    internal fun store(context: Context, mime: String, expectedDigest: String?,
                      write: (java.io.OutputStream) -> Unit): String {
        val dir = File(context.filesDir, "mms-import").apply { mkdirs() }
        val tmp = File.createTempFile(".photo-", ".tmp", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            java.security.DigestOutputStream(tmp.outputStream().buffered(), digest).use(write)
            val actual = hex(digest.digest())
            if (tmp.length() == 0L || expectedDigest != null && actual != expectedDigest) {
                throw IOException("Photo data is incomplete or corrupted")
            }
            val file = File(dir, "$actual.${SmsIeBackup.extensionFor(mime)}")
            if (!tmp.renameTo(file)) throw IOException("Cannot save restored photo")
            return FileProvider.getUriForFile(context.applicationContext, "${context.packageName}.fileprovider", file).toString()
        } finally {
            tmp.delete()
        }
    }

    @Synchronized private fun installation(context: Context): String {
        val p = context.getSharedPreferences("photo_backup_origin", Context.MODE_PRIVATE)
        return p.getString("id", null) ?: UUID.randomUUID().toString().also {
            check(p.edit().putString("id", it).commit())
        }
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private inline fun transaction(db: SQLiteDatabase, action: () -> Unit) {
        db.beginTransaction()
        try {
            action()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
