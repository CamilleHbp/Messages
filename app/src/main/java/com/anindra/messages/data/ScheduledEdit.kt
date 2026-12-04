package com.anindra.messages.data

internal data class ScheduledEdit(val body: String, val timestamp: Long, val photos: List<String>) {
    fun validFor(original: ScheduledMessage, now: Long): Boolean {
        if (timestamp <= now || body.length > 1600 || (body.isBlank() && photos.isEmpty())) return false
        val originals = photos.filterNot { it.startsWith("content://") }
        return originals.distinct().size == originals.size &&
            originals.all { token -> token.toIntOrNull()?.let { index -> index in 0 until original.photoCount && index.toString() == token } == true }
    }
}

internal enum class ScheduledEditResult { SAVED, GONE, CHANGED, FAILED }
