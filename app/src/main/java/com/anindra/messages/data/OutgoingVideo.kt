package com.anindra.messages.data

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.anindra.messages.mms.SendReqBuilder
import com.anindra.messages.mms.spi.BudgetPolicy
import com.anindra.messages.sms.MmsFacade
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal object OutgoingVideo {
    fun isComposerVideo(uri: String): Boolean =
        uri.startsWith("content://com.anindra.messages.fileprovider/composer-media/mms-video-")

    fun budget(cap: Int, caption: String, parts: Int): Long =
        BudgetPolicy.attachmentBudget(cap, caption.toByteArray(Charsets.UTF_8).size, SendReqBuilder.partCount(caption, parts))

    fun remaining(context: Context, sim: Int, caption: String, attachments: List<Uri>, adding: Boolean): Long {
        val cap = MmsFacade.profiles(context).of(sim).maxMessageSize()
        val videos = attachments.filter { isComposerVideo(it.toString()) }
        val bytes = videos.sumOf { File(context.filesDir, "composer-media/${it.lastPathSegment}").length() }
        return budget(cap, caption, attachments.size + if (adding) 1 else 0) - bytes
    }

    sealed interface Pick {
        data class Saved(val uri: Uri) : Pick
        data object TooLarge : Pick
        data object Unreadable : Pick
    }

    fun copy(context: Context, source: Uri, available: Long): Pick {
        if (available <= 0) return Pick.TooLarge
        var temporary: File? = null
        try {
            val type = MmsSupport.mime(context.contentResolver.getType(source).orEmpty())
            if (!type.startsWith("video/")) return Pick.Unreadable
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: return Pick.Unreadable
            val directory = File(context.filesDir, "composer-media").apply { mkdirs() }
            val file = File.createTempFile("mms-video-", ".$extension", directory)
            temporary = file
            val size = context.contentResolver.openInputStream(source)?.use { input ->
                file.outputStream().use { output -> copyBounded(input, output, available) }
            } ?: return Pick.Unreadable
            if (size > available) return Pick.TooLarge
            if (size == 0L) return Pick.Unreadable
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            temporary = null
            return Pick.Saved(uri)
        } catch (_: Exception) {
            return Pick.Unreadable
        } finally {
            temporary?.delete()
        }
    }

    fun copyBounded(input: InputStream, output: OutputStream, available: Long): Long {
        var count = 0L
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return count
            count += read
            if (count > available) return count
            output.write(buffer, 0, read)
        }
    }
}
