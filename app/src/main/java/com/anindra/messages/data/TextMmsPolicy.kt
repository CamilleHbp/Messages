package com.anindra.messages.data

internal object TextMmsPolicy {
    fun useMms(recipients: Int, groupMms: Boolean, longTextMms: Boolean, segments: () -> Int): Boolean {
        if (recipients > 1) return groupMms
        if (!longTextMms) return false
        return try { segments() > 1 } catch (_: RuntimeException) { false }
    }
}
