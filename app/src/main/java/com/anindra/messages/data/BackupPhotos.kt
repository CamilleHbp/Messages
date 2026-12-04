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

/** The attachment tables exist only in the exported SQLite snapshot. */
internal object BackupPhotos {
    private const val CHUNK_BYTES = 64 * 1024

    private const val MEDIA_COLUMNS = "id,media_type,media_uri,photo_part_ids,photo_uris,rich_parts,audio_part_ids"
    private const val MEDIA_ROWS = "media_type!='text' OR rich_parts!='' OR audio_part_ids!=''"

    private fun attachments(row: android.database.Cursor): List<RichPart> {
        val message = Message(row.getLong(0), 0, "", 0, false, "", row.getString(1), row.getString(2).orEmpty(),
            imagePartIds = row.getString(3).orEmpty().split(',').mapNotNull(String::toLongOrNull),
            storedPhotoUris = PhotoUris.decode(row.getString(4)), richParts = RichPart.decode(row.getString(5)),
            audioPartIds = row.getString(6).orEmpty().split(',').mapNotNull(String::toLongOrNull))
        return message.photoUris.map { RichPart("image", it) } + message.richParts.filter { it.kind != RichPart.AUDIO } +
            message.audioUris.map { RichPart(RichPart.AUDIO, it) }
    }

    fun embed(context: Context, snapshot: File) {
        SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.disableWriteAheadLogging()
            transaction(db) {
                db.execSQL("CREATE TABLE backup_photos(message_id INTEGER, position INTEGER, mime TEXT NOT NULL, digest TEXT NOT NULL, kind TEXT NOT NULL, PRIMARY KEY(message_id,position))")
                db.execSQL("CREATE TABLE backup_photo_chunks(message_id INTEGER, position INTEGER, chunk INTEGER, bytes BLOB NOT NULL, PRIMARY KEY(message_id,position,chunk))")
                db.execSQL("CREATE TABLE backup_photo_origin(installation TEXT NOT NULL)")
                db.execSQL("INSERT INTO backup_photo_origin VALUES(?)", arrayOf(installation(context)))
                db.rawQuery("SELECT $MEDIA_COLUMNS FROM messages WHERE $MEDIA_ROWS", null).use { rows ->
                    while (rows.moveToNext()) {
                        val id = rows.getLong(0)
                        attachments(rows).forEachIndexed { index, part ->
                            val uri = Uri.parse(part.uri)
                            if (uri.scheme != "content") throw IOException("Unreadable attachment in message $id")
                            var inline: String? = null
                            val providerMime = if (uri.authority == "mms")
                                context.contentResolver.query(uri, arrayOf("ct", "text"), null, null, null)?.use {
                                    if (!it.moveToFirst()) null else {
                                        if (part.kind == RichPart.CARD) inline = it.getString(1)?.takeIf(String::isNotBlank)
                                        it.getString(0)
                                    }
                                } else null
                            val mime = providerMime ?: restoredMime(context, uri) ?: context.contentResolver.getType(uri) ?: MmsSupport.defaultAttachmentMime(null, part.uri)
                            val digest = MessageDigest.getInstance("SHA-256")
                            val stream = inline?.let { ContactCard.inlineText(it).byteInputStream() } ?: sourceStream(context, uri)
                                ?: throw IOException("Cannot read attachment ${index + 1} in message $id")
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
                                if (seq == 0) throw IOException("Empty attachment ${index + 1} in message $id")
                            }
                            db.execSQL("INSERT INTO backup_photos VALUES(?,?,?,?,?)", arrayOf(id, index, mime, hex(digest.digest()), part.kind))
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

    fun unpack(context: Context, staged: File): Set<String> {
        val verifiedRichUris = mutableSetOf<String>()
        SQLiteDatabase.openDatabase(staged.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            if (!db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='backup_photos'", null)
                    .use { it.moveToFirst() }) return emptySet()
            db.disableWriteAheadLogging()
            val portableRich = db.rawQuery("PRAGMA table_info(backup_photos)", null).use { columns ->
                generateSequence { if (columns.moveToNext()) columns.getString(1) else null }.any { it == "kind" }
            }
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
                val messagesQuery = if (portableRich)
                    "SELECT $MEDIA_COLUMNS,sys_id FROM messages WHERE $MEDIA_ROWS"
                else "SELECT id,sys_id FROM messages WHERE id IN (SELECT message_id FROM backup_photos)"
                db.rawQuery(messagesQuery, null).use { messages ->
                    while (messages.moveToNext()) {
                        val id = messages.getLong(0)
                        val parts = mutableListOf<RichPart>()
                        val kind = if (portableRich) "kind" else "'image'"
                        db.rawQuery("SELECT position,mime,digest,$kind FROM backup_photos WHERE message_id=? ORDER BY position",
                            arrayOf(id.toString())).use { photos ->
                            while (photos.moveToNext()) {
                                val position = photos.getInt(0)
                                if (position != parts.size) throw IOException("Missing attachment in backup message $id")
                                val uri = store(context, photos.getString(1), photos.getString(2)) { sink ->
                                    db.rawQuery("SELECT chunk,bytes FROM backup_photo_chunks WHERE message_id=? AND position=? ORDER BY chunk",
                                        arrayOf(id.toString(), position.toString())).use { chunks ->
                                        var expected = 0
                                        while (chunks.moveToNext()) {
                                            if (chunks.getInt(0) != expected++) throw IOException("Missing attachment data")
                                            sink.write(chunks.getBlob(1))
                                        }
                                    }
                                }
                                val partKind = photos.getString(3)
                                if (partKind !in setOf("image", RichPart.CARD, RichPart.VIDEO, RichPart.AUDIO)) {
                                    throw IOException("Unknown attachment kind")
                                }
                                parts += RichPart(partKind, uri)
                                if (partKind != "image") verifiedRichUris += uri
                            }
                        }
                        if (portableRich && attachments(messages).map { it.kind } != parts.map { it.kind }) {
                            throw IOException("Incomplete attachments in backup message $id")
                        }
                        if (parts.isEmpty()) continue
                        val photos = parts.filter { it.kind == "image" }.map { it.uri }
                        db.execSQL("UPDATE messages SET photo_uris=?, media_uri=?, photo_part_ids=NULL WHERE id=?",
                            arrayOf(PhotoUris.encode(photos), parts.first().uri, id))
                        if (portableRich) {
                            db.execSQL("UPDATE messages SET rich_parts=?, audio_part_ids='' WHERE id=?",
                                arrayOf(RichPart.encode(parts.filter { it.kind != "image" }), id))
                        }
                        val providerId = messages.getLong(messages.getColumnIndexOrThrow("sys_id"))
                        if (!sameInstallation || providerId > 0 && providerId !in liveMmsIds) {
                            db.execSQL("UPDATE messages SET sys_id=0,audio_part_ids=NULL WHERE id=?", arrayOf(id))
                            db.execSQL("DELETE FROM message_provider_ids WHERE message_id=?", arrayOf(id))
                        }
                    }
                }
                val hasRichParts = db.rawQuery("PRAGMA table_info(messages)", null).use { cursor ->
                    val name = cursor.getColumnIndexOrThrow("name")
                    generateSequence { if (cursor.moveToNext()) cursor.getString(name) else null }.any { it == "rich_parts" }
                }
                if (!portableRich && !sameInstallation && hasRichParts) {
                    db.execSQL("DELETE FROM message_provider_ids WHERE message_id IN (SELECT id FROM messages WHERE rich_parts!='')")
                    db.execSQL("UPDATE messages SET rich_parts=NULL,sys_id=0,media_uri=CASE WHEN media_type IN ('contact','video') THEN '' ELSE media_uri END WHERE rich_parts!=''")
                }
                if (!portableRich && !sameInstallation) {
                    db.execSQL("DELETE FROM message_provider_ids WHERE message_id IN (SELECT id FROM messages WHERE audio_part_ids!='')")
                    db.execSQL("UPDATE messages SET audio_part_ids=NULL,sys_id=0 WHERE audio_part_ids!=''")
                }
                db.execSQL("DROP TABLE backup_photo_chunks")
                db.execSQL("DROP TABLE backup_photos")
                db.execSQL("DROP TABLE backup_photo_origin")
            }
            db.execSQL("VACUUM")
        }
        return verifiedRichUris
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
                throw IOException("Attachment data is incomplete or corrupted")
            }
            val extension = when {
                RichPart.isCardMime(mime) -> "vcf"
                mime.startsWith("image/") -> SmsIeBackup.extensionFor(mime)
                else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(MmsSupport.mime(mime)) ?: "bin"
            }
            val file = File(dir, "$actual.$extension")
            if (!tmp.renameTo(file)) throw IOException("Cannot save restored attachment")
            val uri = FileProvider.getUriForFile(context.applicationContext, "${context.packageName}.fileprovider", file)
            return if (mime.startsWith("image/")) uri.toString()
                else uri.buildUpon().appendQueryParameter("mime", MmsSupport.mime(mime)).build().toString()
        } finally {
            tmp.delete()
        }
    }

    fun restoredMime(context: Context, uri: Uri): String? =
        if (uri.authority == "${context.packageName}.fileprovider" && uri.pathSegments.firstOrNull() == "mms-import") {
            uri.getQueryParameter("mime")?.takeIf { it.startsWith("audio/") || it.startsWith("video/") || RichPart.isCardMime(it) }
        } else null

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
