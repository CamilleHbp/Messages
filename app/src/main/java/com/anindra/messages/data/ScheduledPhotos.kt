package com.anindra.messages.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.IOException
import java.io.InputStream

internal object ScheduledPhotos {
    // Stay below the CursorWindow limit even when the original photo is large.
    internal const val CHUNK_BYTES = 64 * 1024
    const val COUNT = "(SELECT COUNT(*) FROM scheduled_photo_chunks p WHERE p.schedule_id=scheduled_messages.id AND p.chunk=0)"

    fun createTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE scheduled_photo_chunks(
            schedule_id INTEGER NOT NULL REFERENCES scheduled_messages(id) ON DELETE CASCADE,
            position INTEGER NOT NULL, chunk INTEGER NOT NULL, mime TEXT NOT NULL, bytes BLOB NOT NULL,
            PRIMARY KEY(schedule_id,position,chunk))""")
        db.execSQL("""CREATE TRIGGER delete_scheduled_photos AFTER DELETE ON scheduled_messages
            BEGIN DELETE FROM scheduled_photo_chunks WHERE schedule_id=OLD.id; END""")
    }

    fun stage(context: Context, db: SQLiteDatabase, id: Long, photos: List<Uri>) {
        photos.forEachIndexed { index, uri ->
            stagePhoto(context, db, id, index, uri)
        }
    }

    private fun stagePhoto(context: Context, db: SQLiteDatabase, id: Long, index: Int, uri: Uri) {
        val resolver = context.contentResolver
        val mime = MmsSupport.defaultAttachmentMime(resolver.getType(uri), uri.toString())
        require(MmsSupport.isImage(mime)) { "Only photos can be scheduled" }
        val stream = resolver.openInputStream(uri) ?: throw IOException("Scheduled photo unavailable")
        stream.use { input ->
            writeChunks(input) { chunk, bytes ->
                db.execSQL("INSERT INTO scheduled_photo_chunks VALUES(?,?,?,?,?)", arrayOf(id, index, chunk, mime, bytes))
            }
        }
    }

    fun applyEdit(context: Context, db: SQLiteDatabase, row: ScheduledMessage, photos: List<String>) {
        if (photos == List(row.photoCount) { it.toString() }) return
        val id = row.id
        // Negative positions temporarily hold existing photos while the edited list is assembled.
        db.execSQL("UPDATE scheduled_photo_chunks SET position=-1-position WHERE schedule_id=?", arrayOf(id))
        photos.forEachIndexed { index, value ->
            val old = value.toIntOrNull()
            if (old == null) stagePhoto(context, db, id, index, Uri.parse(value))
            else db.execSQL("UPDATE scheduled_photo_chunks SET position=? WHERE schedule_id=? AND position=?",
                arrayOf(index, id, -1-old))
        }
        db.delete("scheduled_photo_chunks", "schedule_id=? AND position<0", arrayOf(id.toString()))
    }

    fun thumbnail(context: Context, db: SQLiteDatabase, row: ScheduledMessage, position: Int): Bitmap? {
        val file = File.createTempFile("scheduled-preview-", ".tmp", context.cacheDir)
        try {
            file.outputStream().use { output ->
                db.rawQuery("""SELECT p.bytes FROM scheduled_photo_chunks p JOIN scheduled_messages s ON s.id=p.schedule_id
                    WHERE s.id=? AND s.edit_revision=? AND p.position=? ORDER BY p.chunk""",
                    arrayOf(row.id.toString(), row.editRevision.toString(), position.toString())).use { chunks ->
                    while (chunks.moveToNext()) output.write(chunks.getBlob(0))
                }
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > 384) sample *= 2
            options.inSampleSize = sample
            options.inJustDecodeBounds = false
            return BitmapFactory.decodeFile(file.path, options)
        } finally {
            file.delete()
        }
    }

    internal fun writeChunks(input: InputStream, write: (Int, ByteArray) -> Unit) {
        val buffer = ByteArray(CHUNK_BYTES)
        var chunk = 0
        while (true) {
            val length = input.read(buffer)
            if (length < 0) break
            if (length > 0) write(chunk++, if (length == buffer.size) buffer else buffer.copyOf(length))
        }
        if (chunk == 0) throw IOException("Empty scheduled photo")
    }

    fun restore(context: Context, db: SQLiteDatabase, id: Long): List<String> {
        val result = mutableListOf<String>()
        db.rawQuery("SELECT position,mime FROM scheduled_photo_chunks WHERE schedule_id=? AND chunk=0 ORDER BY position",
            arrayOf(id.toString())).use { photos ->
            while (photos.moveToNext()) {
                val position = photos.getInt(0)
                check(position == result.size)
                result += BackupPhotos.store(context, photos.getString(1), null) { sink ->
                    db.rawQuery("SELECT bytes FROM scheduled_photo_chunks WHERE schedule_id=? AND position=? ORDER BY chunk",
                        arrayOf(id.toString(), position.toString())).use { chunks ->
                        while (chunks.moveToNext()) sink.write(chunks.getBlob(0))
                    }
                }
            }
        }
        return result
    }
}
