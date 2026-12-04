package com.anindra.messages.data

import org.json.JSONArray
import org.json.JSONObject

data class RecipientSend(
    val address: String,
    val attempt: Int = 1,
    val parts: Int = 1,
    val sent: Set<Int> = emptySet(),
    val delivered: Set<Int> = emptySet(),
    val failed: Boolean = false,
    val failureReason: String = "",
    val direct: Boolean = false,
    val reportsRequested: Boolean? = null,
    val deliveryFailed: Set<Int> = emptySet()
) {
    val status: String get() = when {
        failed -> "failed"
        delivered.size == parts -> "delivered"
        sent.size == parts -> "sent"
        else -> "sending"
    }

    fun result(generation: Int, part: Int, count: Int, receipt: Boolean, ok: Boolean, reason: String = ""): RecipientSend {
        if (receipt) return if (ok) receipt(generation, part, count, DeliveryReport.Delivered) else this
        if (!accepts(generation, part, count)) return this
        if (!ok) return if (part in sent) this else copy(parts = count, failed = true, failureReason = reason)
        return copy(parts = count, sent = sent + part)
    }

    fun receipt(generation: Int, part: Int, count: Int, report: DeliveryReport): RecipientSend {
        if (!accepts(generation, part, count) || reportsRequested == false ||
            part in delivered || part in deliveryFailed) return this
        return copy(
            parts = count, sent = sent + part,
            delivered = if (report == DeliveryReport.Delivered) delivered + part else delivered,
            deliveryFailed = if (report == DeliveryReport.Failed) deliveryFailed + part else deliveryFailed
        )
    }

    private fun accepts(generation: Int, part: Int, count: Int): Boolean =
        attempt == generation && part in 0 until count && !failed &&
            (parts == count || (reportsRequested == null && sent.isEmpty()))

    companion object {
        fun displayOrder(rows: List<RecipientSend>) = rows.sortedByDescending { it.failed }

        fun aggregate(rows: List<RecipientSend>): String = when {
            rows.all { it.status == "delivered" } -> "delivered"
            rows.all { it.failed } -> "failed"
            rows.any { it.failed } -> "partial"
            rows.any { it.status == "sending" } -> "sending"
            else -> "sent"
        }

        fun encode(rows: List<RecipientSend>): String = JSONArray().apply {
            rows.forEach { r -> put(JSONObject().apply {
                if (r.failureReason.isNotEmpty()) put("reason", r.failureReason)
                if (r.direct) put("direct", true)
                r.reportsRequested?.let { put("reportsRequested", it) }
                if (r.deliveryFailed.isNotEmpty()) put("deliveryFailed", JSONArray(r.deliveryFailed))
                put("address", r.address); put("attempt", r.attempt); put("parts", r.parts)
                put("sent", JSONArray(r.sent)); put("delivered", JSONArray(r.delivered)); put("failed", r.failed)
            }) }
        }.toString()

        fun decode(raw: String): List<RecipientSend> {
            if (raw.isEmpty()) return emptyList()
            val array = JSONArray(raw)
            fun indices(a: JSONArray) = (0 until a.length()).map(a::getInt).toSet()
            return List(array.length()) { i ->
                val obj = array.getJSONObject(i)
                RecipientSend(obj.getString("address"), obj.getInt("attempt"), obj.getInt("parts"),
                    indices(obj.getJSONArray("sent")), indices(obj.getJSONArray("delivered")), obj.getBoolean("failed"), obj.optString("reason"),
                    obj.optBoolean("direct"), if (obj.has("reportsRequested")) obj.getBoolean("reportsRequested") else null,
                    obj.optJSONArray("deliveryFailed")?.let(::indices).orEmpty())
            }
        }
    }
}
