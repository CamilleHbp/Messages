package com.anindra.messages.data

internal object ReplyArchivePolicy {
    /** Provider MMS dates have second precision. Compare to the end of that second. */
    fun arrivalCutoff(receivedAt: Long, mms: Boolean): Long =
        if (mms) receivedAt - receivedAt % 1000 + 999 else receivedAt

    fun canReturn(enabled: Boolean, incoming: Boolean, kind: InboundKind): Boolean =
        enabled && incoming && kind == InboundKind.NORMAL
}
