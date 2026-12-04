package com.anindra.messages.data

enum class DeliveryReport {
    Pending, Delivered, Failed;

    companion object {
        fun fromStatus(format: String, status: Int): DeliveryReport? = when (format) {
            "3gpp" -> when (status) {
                0 -> Delivered
                1, 2, in 0x20..0x3f -> Pending
                in 0x40..0x7f -> Failed
                else -> null
            }
            "3gpp2" -> when {
                status and 0xFC_C0_FFFF.toInt() != 0 -> null
                (status ushr 24) == 3 -> Failed
                (status ushr 24) == 2 -> Pending
                (status ushr 24) == 0 -> if ((status ushr 16) == 2) Delivered else Pending
                else -> null
            }
            else -> null
        }
    }
}
