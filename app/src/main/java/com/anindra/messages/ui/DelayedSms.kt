package com.anindra.messages.ui

internal class DelayedSms(val text: String, val simId: Int) {
    fun isCurrent(pending: DelayedSms?) = pending === this
}
