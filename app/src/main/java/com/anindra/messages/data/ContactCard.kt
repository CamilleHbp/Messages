package com.anindra.messages.data

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

data class ContactCard(val name: String, val phones: List<String>) {
    fun encode(): String {
        fun escape(text: String) = text.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n")
            .replace(";", "\\;").replace(",", "\\,")
        return buildString {
            append("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:").append(escape(name)).append("\r\n")
            append("N:").append(escape(name)).append(";;;;\r\n")
            phones.forEach { append("TEL:").append(escape(it)).append("\r\n") }
            append("END:VCARD\r\n")
        }
    }

    companion object {
        const val MAX_BYTES = 512 * 1024

        fun inlineText(value: String): String {
            val decoded = value.toByteArray(Charsets.ISO_8859_1).toString(Charsets.UTF_8)
            return if ('\uFFFD' in decoded || value.any { it.code > 255 }) value else decoded
        }

        fun parse(source: String): List<ContactCard> {
            val result = mutableListOf<ContactCard>()
            var active = false
            var name = ""
            var fallback = ""
            val phones = linkedSetOf<String>()
            val unfolded = source.replace("\r\n", "\n").replace('\r', '\n').replace(Regex("\n[ \t]"), "")
            val lines = unfolded.lineSequence().iterator()
            while (lines.hasNext()) {
                val line = lines.next()
                val header = line.substringBefore(':')
                if (header.length == line.length) continue
                val field = header.substringBefore(';').substringAfterLast('.').uppercase()
                var value = line.substringAfter(':')
                if (field == "BEGIN" && value.equals("VCARD", true)) {
                    active = true
                    name = ""
                    fallback = ""
                    phones.clear()
                    continue
                }
                if (!active) continue
                if (field == "END" && value.equals("VCARD", true)) {
                    val display = name.ifBlank { fallback }.ifBlank { phones.firstOrNull().orEmpty() }
                    if (display.isNotBlank()) result += ContactCard(display, phones.toList())
                    active = false
                    continue
                }
                if (field !in setOf("FN", "N", "TEL")) continue
                if (header.contains("QUOTED-PRINTABLE", ignoreCase = true)) {
                    while (value.endsWith('=') && lines.hasNext()) value = value.dropLast(1) + lines.next()
                    val charset = header.split(';').firstOrNull { it.startsWith("CHARSET=", true) }
                        ?.substringAfter('=')?.trim('"')?.let { runCatching { Charset.forName(it) }.getOrNull() }
                    value = decodeQuoted(value, charset ?: Charsets.UTF_8)
                }
                when (field) {
                    "FN" -> name = unescape(value).trim()
                    "N" -> fallback = value.split(Regex("(?<!\\\\);")).filter(String::isNotBlank).joinToString(" ") { unescape(it) }
                    "TEL" -> unescape(value).trim().removePrefix("tel:").takeIf(String::isNotBlank)?.let(phones::add)
                }
            }
            return result
        }

        private fun unescape(value: String) = Regex("""\\(.)""").replace(value) {
            val character = it.groupValues[1]
            if (character.equals("n", true)) "\n" else character
        }

        private fun decodeQuoted(value: String, charset: Charset): String {
            val bytes = ByteArrayOutputStream()
            var index = 0
            while (index < value.length) {
                val byte = if (value[index] == '=' && index + 2 < value.length)
                    value.substring(index + 1, index + 3).toIntOrNull(16) else null
                if (byte != null) {
                    bytes.write(byte)
                    index += 3
                } else {
                    val end = index + Character.charCount(value.codePointAt(index))
                    bytes.write(value.substring(index, end).toByteArray(charset))
                    index = end
                }
            }
            return bytes.toByteArray().toString(charset)
        }
    }
}
