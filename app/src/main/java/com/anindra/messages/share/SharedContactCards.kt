package com.anindra.messages.share

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.anindra.messages.data.ContactCard
import com.anindra.messages.mms.fit.AttachmentReader
import java.io.File

internal object SharedContactCards {
    fun outgoingText(source: String): String? =
        ContactCard.parse(source.removePrefix("\uFEFF")).takeIf { it.isNotEmpty() }?.joinToString("") { it.encode() }

    fun stage(context: Context, streams: List<Uri>): List<Uri> {
        val files = mutableListOf<File>()
        return try {
            val directory = File(context.filesDir, "composer-media").apply { mkdirs() }
            streams.map { uri ->
                require(uri.scheme == "content" && uri.authority != "${context.packageName}.fileprovider")
                val bytes = requireNotNull(context.contentResolver.openInputStream(uri)?.use {
                    AttachmentReader.readBounded(it, ContactCard.MAX_BYTES.toLong())
                })
                val text = requireNotNull(outgoingText(bytes.toString(Charsets.UTF_8)))
                require(text.toByteArray().size <= ContactCard.MAX_BYTES)
                val file = File.createTempFile("shared-contact-", ".vcf", directory)
                files.add(file)
                file.writeText(text)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        } catch (_: Exception) {
            files.forEach { it.delete() }
            emptyList()
        }
    }
}
