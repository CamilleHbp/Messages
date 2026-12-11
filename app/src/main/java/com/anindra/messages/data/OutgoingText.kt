package com.anindra.messages.data

import java.text.Normalizer

internal data class OutgoingText(val body: String, val smsParts: Int?, val useMms: Boolean)

private val latinLetter = Regex("""\p{IsLatin}\p{M}*""")
private val marks = Regex("""\p{M}+""")
private const val gsmLetters = "éèùìòÇØøÅåÆæßÉÄÖÑÜäöñüà"

internal fun prepareOutgoingText(
    body: String,
    simpleCharacters: Boolean,
    recipients: Int,
    groupMms: Boolean,
    longTextMms: Boolean,
    count: (String) -> Int
): OutgoingText {
    if (recipients > 1 && groupMms) return OutgoingText(body, null, true)
    fun parts(text: String): Int? = try {
        count(text).takeIf { it > 0 }
    } catch (_: RuntimeException) {
        null
    }

    var bestText = body
    val originalCount = parts(body) ?: return OutgoingText(body, null, false)
    var bestCount = originalCount
    if (simpleCharacters && bestCount > 1) {
        for (candidate in simplerVersions(body)) {
            val candidateCount = parts(candidate) ?: continue
            if (candidateCount < bestCount) {
                bestText = candidate
                bestCount = candidateCount
                if (candidateCount == 1) break
            }
        }
    }
    val useMms = TextMmsPolicy.useMms(recipients, groupMms, longTextMms) { bestCount }
    return OutgoingText(if (useMms) body else bestText, bestCount, useMms)
}

private fun simplerVersions(body: String): Sequence<String> = sequence {
    val composed = latinLetter.replace(body) { Normalizer.normalize(it.value, Normalizer.Form.NFC) }
    if (composed != body) yield(composed)

    val plain = buildString {
        for (ch in composed) {
            when (ch) {
                '‘', '’' -> append('\'')
                '“', '”', '«', '»' -> append('"')
                '–', '—', '‑' -> append('-')
                '…' -> append("...")
                '\u00a0', '\u202f' -> append(' ')
                else -> append(ch)
            }
        }
    }
    if (plain != composed) yield(plain)

    val folded = latinLetter.replace(plain) { match ->
        val letter = match.value
        if (letter.length == 1 && (letter[0].code < 128 || letter[0] in gsmLetters)) {
            letter
        } else {
            val base = marks.replace(Normalizer.normalize(letter, Normalizer.Form.NFD), "")
            base.takeIf { it.length == 1 && (it[0] in 'a'..'z' || it[0] in 'A'..'Z') } ?: letter
        }
    }
    if (folded != plain) yield(folded)
}
