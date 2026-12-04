package com.anindra.messages.data

/** Resolves the effective sending SIM against the currently available ones. */
object SimSelection {
    fun reply(preferred: Int, receivedOn: Int, appDefault: Int, active: List<SimCard>?): Int =
        listOf(preferred, receivedOn, appDefault).firstOrNull { id ->
            id >= 0 && (active == null || active.any { it.subscriptionId == id })
        } ?: -1

    /** The persisted subscription id if it still exists in [sims], otherwise -1
     *  (system default). A saved id that no longer matches any SIM — removed SIM,
     *  or the debug fake list being turned off — must not surface as "Unknown
     *  SIM". */
    fun effective(persistedId: Int, sims: List<SimCard>): Int = when {
        persistedId == -1 -> -1
        sims.any { it.subscriptionId == persistedId } -> persistedId
        else -> -1
    }
}
