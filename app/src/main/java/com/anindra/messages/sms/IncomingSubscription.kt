package com.anindra.messages.sms

import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionManager
import com.anindra.messages.data.SimCards

internal fun receivedSubscription(context: Context, intent: Intent): Int {
    for (key in listOf(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, "subscription")) {
        val id = intent.getIntExtra(key, -1)
        if (id >= 0) return id
    }
    val slot = intent.getIntExtra("phone", intent.getIntExtra("slot", -1))
    return if (slot < 0) -1 else SimCards.load(context).firstOrNull { it.slotIndex == slot }?.subscriptionId ?: -1
}
