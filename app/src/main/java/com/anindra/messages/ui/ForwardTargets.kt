package com.anindra.messages.ui

import com.anindra.messages.data.AddressIdentity
import com.anindra.messages.data.Conversation

data class ForwardTarget(
    val name: String?,
    val number: String,
    val conversationId: Long? = null,
    val recipientCount: Int = 1
)

/**
 * Who a message can be forwarded to.
 *
 * Contacts alone are not enough: the person you most want to forward to is
 * usually someone you have already messaged but never saved, so recent
 * conversations are offered too, and a number typed into the search box becomes
 * a target of its own. Without those two the picker looks broken on a device
 * whose contacts are sparse.
 */
object ForwardTargets {

    /** Long enough to be a real number, short enough to allow an extension. */
    private const val MIN_TYPED_DIGITS = 5

    fun digits(value: String): String = value.filter { it.isDigit() }

    fun build(
        contacts: List<Contact>,
        conversations: List<Conversation>,
        query: String
    ): List<ForwardTarget> {
        val queryDigits = if (AddressIdentity.isNumberQuery(query)) digits(query) else ""
        val rows = LinkedHashMap<String, ForwardTarget>()

        contacts.forEach { contact ->
            val key = digits(contact.number)
            if (key.isNotEmpty() && key !in rows) {
                rows[key] = ForwardTarget(contact.name.ifBlank { null }, contact.number)
            }
        }
        conversations.sortedByDescending { it.timestamp }.forEach { conversation ->
            val number = digits(conversation.address)
            if (conversation.recipientCount > 1) {
                rows["group/${conversation.id}"] = ForwardTarget(
                    conversation.groupTitle.ifBlank { conversation.name }.ifBlank { null },
                    conversation.address, conversation.id, conversation.recipientCount
                )
            } else if (number.isNotEmpty() && rows[number]?.conversationId == null) {
                val name = rows[number]?.name ?: conversation.name.ifBlank { null }
                rows[number] = ForwardTarget(name, conversation.address, conversation.id)
            }
        }

        val matched = rows.values.filter { matches(it, query, queryDigits) }

        if (queryDigits.length >= MIN_TYPED_DIGITS) {
            val exactGroup = matched.any { it.recipientCount > 1 && digits(it.number) == queryDigits }
            val exactPerson = matched.any { it.recipientCount == 1 && digits(it.number) == queryDigits }
            if (matched.isEmpty() || (exactGroup && !exactPerson)) {
                return listOf(ForwardTarget(null, query.trim())) + matched
            }
        }
        // No row cap: targets are ordered by contact name, so truncating hid
        // everyone past the cut-off and left a phone with many contacts able to
        // scroll no further than the names beginning with A. The picker is a
        // LazyColumn, so a long list costs nothing to scroll.
        return matched
    }

    private fun matches(target: ForwardTarget, query: String, queryDigits: String): Boolean {
        if (query.isBlank()) return true
        if (target.name?.contains(query, ignoreCase = true) == true) return true
        val number = digits(target.number)
        return queryDigits.isNotEmpty() && number.isNotEmpty() && (number.contains(queryDigits) || queryDigits.contains(number))
    }
}
