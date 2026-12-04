package com.anindra.messages.data

data class RichPart(val kind: String, val uri: String) {
    companion object {
        const val AUDIO = "audio"
        const val CARD = "contact"
        const val VIDEO = "video"

        fun isCardMime(type: String) = MmsSupport.mime(type) in setOf("text/vcard", "text/x-vcard", "text/directory", "application/vcard", "application/x-vcard")
        fun isCardFile(uri: String) = uri.substringBefore('?').endsWith(".vcf", ignoreCase = true)
        fun encode(parts: List<RichPart>) = parts.joinToString("\n") { "${it.kind}|${it.uri}" }
        fun decode(encoded: String?) = encoded.orEmpty().lineSequence().mapNotNull { line ->
            val kind = line.substringBefore('|')
            val uri = line.substringAfter('|', "")
            if ((kind == CARD || kind == VIDEO || kind == AUDIO) && uri.startsWith("content://")) RichPart(kind, uri) else null
        }.toList()
    }
}
