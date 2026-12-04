package com.anindra.messages.sms

internal object ForegroundTracker {
    @Volatile
    var isAppInForeground: Boolean = false
        private set

    fun setAppForeground(value: Boolean) { isAppInForeground = value }
}
