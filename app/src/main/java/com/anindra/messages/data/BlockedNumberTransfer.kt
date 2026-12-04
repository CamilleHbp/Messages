package com.anindra.messages.data

import java.io.InputStream
import java.util.Locale

internal object BlockedNumberTransfer {
    fun canonical(address: String, region: String): String {
        val number = AddressIdentity.canonical(address, region)
        return if (AddressIdentity.isNumberQuery(number)) number.filter { it.isDigit() || it == '+' } else number
    }

    fun key(address: String, region: String) = canonical(address, region).lowercase(Locale.ROOT)

    fun additions(existing: Collection<String>, incoming: Collection<String>, region: String): List<String> {
        val seen = existing.mapTo(mutableSetOf()) { key(it, region) }
        return incoming.map { canonical(it, region) }.filter { seen.add(it.lowercase(Locale.ROOT)) }
    }

    fun exportEntries(raw: List<String>, region: String): List<String> = additions(emptyList(), raw, region)

    fun read(input: InputStream, json: Boolean): List<String> {
        val values = BlockedListFile.read(input, json).let { entries ->
            if (json) entries else entries.flatMap { it.lineSequence().map(String::trim).filter(String::isNotEmpty).toList() }
        }
        require(values.isNotEmpty())
        require(values.all { entry ->
            entry.length <= 255 && entry.none(Char::isISOControl) &&
                (entry.any(Char::isLetter) || (AddressIdentity.isNumberQuery(entry) &&
                    entry.count { it == '+' } <= 1 && '+' !in entry.drop(1)))
        })
        return values
    }
}
