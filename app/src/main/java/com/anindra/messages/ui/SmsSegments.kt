package com.anindra.messages.ui

internal fun multipartCount(draft: String, hasAttachments: Boolean, count: (String) -> Int): Int? {
    if (hasAttachments || draft.isBlank()) return null
    return try {
        count(draft.trim()).takeIf { it > 1 }
    } catch (_: RuntimeException) {
        null
    }
}
