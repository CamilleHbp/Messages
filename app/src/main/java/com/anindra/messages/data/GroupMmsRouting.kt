package com.anindra.messages.data

internal object GroupMmsRouting {
    fun match(groups: Map<Long, Set<String>>, members: Set<String>, sender: String, unknownLocalNumber: Boolean): Long? {
        val candidates = groups.filterValues { it.size > 1 && sender in it }
        candidates.entries.firstOrNull { it.value == members }?.let { return it.key }
        if (!unknownLocalNumber) return null
        // Some carriers include our own number in To but the SIM won't disclose it.
        return candidates.filterValues { members.containsAll(it) && members.size == it.size + 1 }.keys.singleOrNull()
    }
}
