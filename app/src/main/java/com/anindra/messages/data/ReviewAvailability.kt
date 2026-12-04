package com.anindra.messages.data

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ReviewAvailability(val missing: Set<Int>, val active: List<SimCard>?) {
    val firstMissing: Int? get() = missing.minOrNull()

    fun inactive(sim: Int) = sim >= 0 && active != null && active.none { it.subscriptionId == sim }
    fun ready(record: ComposerRecord) = missing.isEmpty() && !inactive(record.simId) &&
        (record.media.isNotEmpty() || record.draft.isNotBlank())

    companion object {
        suspend fun inspect(context: Context, record: ComposerRecord): ReviewAvailability = withContext(Dispatchers.IO) {
            val missing = record.media.indices.filterTo(mutableSetOf()) { i ->
                try {
                    if (RichPart.isCardFile(record.media[i])) return@filterTo context.contentResolver
                        .openInputStream(Uri.parse(record.media[i]))?.use { input ->
                            val bytes = com.anindra.messages.mms.fit.AttachmentReader.readBounded(input, ContactCard.MAX_BYTES.toLong())
                            bytes == null || ContactCard.parse(bytes.toString(Charsets.UTF_8)).isEmpty()
                        } ?: true
                    if (OutgoingVideo.isComposerVideo(record.media[i])) return@filterTo context.contentResolver
                        .openInputStream(Uri.parse(record.media[i]))?.use { it.read() < 0 } ?: true
                    val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(record.media[i]))
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 96).coerceAtLeast(1))
                    }.recycle()
                    false
                } catch (_: Exception) { true }
            }
            ReviewAvailability(missing, SimCards.knownActive(context))
        }
    }
}
