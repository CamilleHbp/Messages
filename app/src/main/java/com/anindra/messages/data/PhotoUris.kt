package com.anindra.messages.data

import org.json.JSONArray

internal object PhotoUris {
    fun encode(uris: List<String>): String = JSONArray(uris).toString()

    fun decode(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        val array = JSONArray(value)
        return List(array.length()) { array.getString(it) }
    }
}
