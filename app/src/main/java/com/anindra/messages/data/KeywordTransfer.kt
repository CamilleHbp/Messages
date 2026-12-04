package com.anindra.messages.data

import com.anindra.messages.mms.fit.AttachmentReader
import java.io.InputStream
import java.nio.ByteBuffer
import org.json.JSONArray
import org.json.JSONTokener

internal object BlockedListFile {
    const val MAX_BYTES = 1024 * 1024

    fun requiresJson(keywords: Collection<String>) = keywords.any { ',' in it }

    fun encode(keywords: Collection<String>, json: Boolean): ByteArray {
        require(json || !requiresJson(keywords))
        val sorted = keywords.sorted()
        val text = if (json) JSONArray(sorted).toString() else sorted.joinToString(",")
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES)
        return bytes
    }

    fun read(input: InputStream, json: Boolean): List<String> {
        val bytes = requireNotNull(AttachmentReader.readBounded(input, MAX_BYTES.toLong()))
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        require(text.none { it.isISOControl() && it !in "\r\n\t" })
        val values = if (json) {
            val tokens = JSONTokener(text)
            val array = tokens.nextValue() as? JSONArray ?: error("Expected keyword list")
            require(tokens.nextClean() == '\u0000')
            List(array.length()) { index -> array.get(index) as? String ?: error("Expected keyword") }
        } else text.split(',')
        return values.map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
    }

    fun mergeKeywords(existing: Set<String>, incoming: Collection<String>): Set<String> {
        val seen = existing.mapTo(mutableSetOf()) { it.lowercase() }
        return existing + incoming.filter { seen.add(it.lowercase()) }
    }
}
