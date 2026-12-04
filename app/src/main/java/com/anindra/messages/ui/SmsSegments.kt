package com.anindra.messages.ui

import java.text.Normalizer

internal fun multipartCount(draft: String, hasAttachments: Boolean, count: (String) -> Int): Int? {
    if (hasAttachments || draft.isBlank()) return null
    return try {
        count(draft.trim()).takeIf { it > 1 }
    } catch (_: RuntimeException) {
        null
    }
}

internal data class ShorterSms(val text: String, val parts: Int)

private val latinLetter = Regex("""\p{IsLatin}\p{M}*""")
private val marks = Regex("""\p{M}+""")
private const val gsmLetters = "éèùìòÇØøÅåÆæßÉÄÖÑÜäöñüà"

internal fun shorterSms(draft: String, originalParts: Int, count: (String) -> Int): ShorterSms? {
    if (originalParts < 2) return null
    val original = draft.trim()
    val candidate = latinLetter.replace(original) { match ->
        val composed = Normalizer.normalize(match.value, Normalizer.Form.NFC)
        when {
            composed.length == 1 && composed[0] in gsmLetters -> composed
            else -> {
                val base = marks.replace(Normalizer.normalize(composed, Normalizer.Form.NFD), "")
                if (base.length == 1 && (base[0] in 'a'..'z' || base[0] in 'A'..'Z')) base else match.value
            }
        }
    }
    if (candidate == original) return null
    val parts = try { count(candidate) } catch (_: RuntimeException) { return null }
    return if (parts in 1 until originalParts) ShorterSms(candidate, parts) else null
}
