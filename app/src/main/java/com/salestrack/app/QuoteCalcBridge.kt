package com.salestrack.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SalesTrackDealer(
    val id: String,
    val name: String,
    val contact: String,
    val phone: String,
    val city: String
)

/**
 * Bridges merged GunneboQuoteCalc data (quotations, custom products, follow-up queue)
 * with SalesTrack's WebView state and unified JSON backups.
 */
object QuoteCalcBridge {
    private const val BRIDGE_PREFS = "salestrack_quote_bridge"
    private const val KEY_PENDING_QUOTES = "pending_quote_followups"

    private const val QC_PREFS = "discount_calc_prefs"
    private const val KEY_CUSTOM_PRODUCTS = "custom_products_json"
    private const val KEY_QUOTE_SEQ = "quote_seq"
    private const val KEY_QUOTE_HISTORY = "quote_history_json"

    fun parseDealers(json: String?): List<SalesTrackDealer> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val list = ArrayList<SalesTrackDealer>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isEmpty()) continue
                list.add(
                    SalesTrackDealer(
                        id = o.optString("id", ""),
                        name = name,
                        contact = o.optString("contact", ""),
                        phone = o.optString("phone", ""),
                        city = o.optString("city", "")
                    )
                )
            }
            list.sortedBy { it.name.lowercase(Locale.US) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun enqueueQuoteFollowup(ctx: Context, q: SavedQuotation) {
        val itemsSummary = if (q.lines.isEmpty()) {
            "Quotation ${q.quoteRef}"
        } else {
            val first = q.lines.first()
            val extra = q.lines.size - 1
            if (extra > 0) "${first.product.name} (Qty ${first.qty}) + $extra item${if (extra == 1) "" else "s"}"
            else "${first.product.name} (Qty ${first.qty})"
        }
        val linesSummary = q.lines.joinToString("; ") { l ->
            val dStr = String.format(Locale.US, "%.2f", l.discountPercent).trimEnd('0').trimEnd('.')
            "${l.product.name} x${l.qty} (${dStr}% off)"
        }
        val fullRemark = buildString {
            append("Quote ${q.quoteRef}")
            if (q.dateStr.isNotBlank()) append(" (${q.dateStr})")
            append(": $linesSummary")
            append(" | Net Basic: ${formatInr(q.totalNetBasic)}")
            append(" + GST: ${formatInr(q.totalGst)}")
            append(" = Final (Incl. GST): ${formatInr(q.grandTotal)}")
            if (q.deliveryWeeks.isNotBlank()) append(" | Delivery: ${q.deliveryWeeks} Wks")
            if (q.validityDays.isNotBlank()) append(" | Validity: ${q.validityDays}d")
            if (q.extraRemarks.isNotBlank()) append(" | Note: ${q.extraRemarks}")
        }
        val payload = JSONObject().apply {
            put("quoteId", q.id)
            put("quoteRef", q.quoteRef)
            put("dateStr", q.dateStr)
            put("customerCompany", q.customerCompany)
            put("customerName", q.customerName)
            put("customerPhone", q.customerPhone)
            put("dealerName", q.dealerName)
            put("deliveryWeeks", q.deliveryWeeks)
            put("validityDays", q.validityDays)
            put("extraRemarks", q.extraRemarks)
            put("totalNetBasic", q.totalNetBasic)
            put("totalGst", q.totalGst)
            put("grandTotal", q.grandTotal)
            put("itemsSummary", itemsSummary)
            put("fullRemark", fullRemark)
        }
        val prefs = ctx.getSharedPreferences(BRIDGE_PREFS, Context.MODE_PRIVATE)
        val arr = try { JSONArray(prefs.getString(KEY_PENDING_QUOTES, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        arr.put(payload)
        prefs.edit().putString(KEY_PENDING_QUOTES, arr.toString()).apply()
    }

    fun consumePendingQuotes(ctx: Context): String {
        val prefs = ctx.getSharedPreferences(BRIDGE_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PENDING_QUOTES, "[]") ?: "[]"
        prefs.edit().putString(KEY_PENDING_QUOTES, "[]").apply()
        return raw
    }

    fun exportBackupJson(ctx: Context): String {
        val p = ctx.getSharedPreferences(QC_PREFS, Context.MODE_PRIVATE)
        return JSONObject().apply {
            put("customProducts", p.getString(KEY_CUSTOM_PRODUCTS, "[]") ?: "[]")
            put("quoteHistory", p.getString(KEY_QUOTE_HISTORY, "[]") ?: "[]")
            put("quoteSeq", p.getInt(KEY_QUOTE_SEQ, 0))
        }.toString()
    }

    fun importBackupJson(ctx: Context, json: String?): Boolean {
        if (json.isNullOrBlank()) return false
        return try {
            val o = JSONObject(json)
            val editor = ctx.getSharedPreferences(QC_PREFS, Context.MODE_PRIVATE).edit()
            if (o.has("customProducts")) editor.putString(KEY_CUSTOM_PRODUCTS, o.optString("customProducts", "[]"))
            if (o.has("quoteHistory")) editor.putString(KEY_QUOTE_HISTORY, o.optString("quoteHistory", "[]"))
            if (o.has("quoteSeq")) editor.putInt(KEY_QUOTE_SEQ, o.optInt("quoteSeq", 0))
            editor.apply()
            true
        } catch (_: Exception) {
            false
        }
    }
}
