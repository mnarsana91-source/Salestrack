package com.salestrack.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DueSummary(
    val date: String,
    val ordersDue: Int,
    val bookingsDue: Int,
    val paymentsDue: Int,
    val todosDue: Int,
    val overdueTotal: Int
) {
    val followUpsDue: Int get() = ordersDue + bookingsDue + todosDue
    val totalDue: Int get() = ordersDue + bookingsDue + paymentsDue + todosDue
}

/**
 * Shared local store for lightweight synced state, notification action queues,
 * digest settings, and auto-backup metadata.
 */
object AppStateStore {
    private const val PREFS = "salestrack_native_state"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_PENDING_ACTIONS = "pending_actions"
    private const val KEY_COMPLETED_IDS = "completed_ids"
    private const val KEY_SNOOZED_DATES = "snoozed_dates"
    private const val KEY_DIGEST_ENABLED = "digest_enabled"
    private const val KEY_DIGEST_TIME = "digest_time"
    private const val KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
    private const val KEY_LAST_AUTO_BACKUP_AT = "last_auto_backup_at"
    private const val KEY_LAST_AUTO_BACKUP_NAME = "last_auto_backup_name"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun todayStr(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(nowMs))
    }

    fun shortDateLabel(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("dd MMM", Locale.US)
        return fmt.format(Date(nowMs))
    }

    fun saveSnapshot(ctx: Context, json: String) {
        val obj = try { JSONObject(json) } catch (e: Exception) { return }
        val p = prefs(ctx)
        val editor = p.edit().putString(KEY_SNAPSHOT, obj.toString())
        if (obj.has("digestEnabled")) editor.putBoolean(KEY_DIGEST_ENABLED, obj.optBoolean("digestEnabled", true))
        if (obj.has("digestTime")) {
            val tm = obj.optString("digestTime", "09:00").ifBlank { "09:00" }
            editor.putString(KEY_DIGEST_TIME, tm)
        }
        if (obj.has("autoBackupEnabled")) editor.putBoolean(KEY_AUTO_BACKUP_ENABLED, obj.optBoolean("autoBackupEnabled", true))
        // Once the web app sends a fresh snapshot and has no pending actions left, clear local overrides
        val pending = readPendingActionsArray(ctx)
        if (pending.length() == 0) {
            editor.remove(KEY_COMPLETED_IDS)
            editor.remove(KEY_SNOOZED_DATES)
        }
        editor.apply()
    }

    fun isDigestEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DIGEST_ENABLED, true)
    fun getDigestTime(ctx: Context): String = prefs(ctx).getString(KEY_DIGEST_TIME, "09:00") ?: "09:00"
    fun setDigestSettings(ctx: Context, enabled: Boolean, time: String) {
        prefs(ctx).edit()
            .putBoolean(KEY_DIGEST_ENABLED, enabled)
            .putString(KEY_DIGEST_TIME, time.ifBlank { "09:00" })
            .apply()
    }

    fun isAutoBackupEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_BACKUP_ENABLED, true)
    fun setAutoBackupEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, enabled).apply()
    }

    fun getLastAutoBackupAt(ctx: Context): Long = prefs(ctx).getLong(KEY_LAST_AUTO_BACKUP_AT, 0L)
    fun getLastAutoBackupName(ctx: Context): String = prefs(ctx).getString(KEY_LAST_AUTO_BACKUP_NAME, "") ?: ""
    fun setLastAutoBackup(ctx: Context, timestampMs: Long, fileName: String) {
        prefs(ctx).edit()
            .putLong(KEY_LAST_AUTO_BACKUP_AT, timestampMs)
            .putString(KEY_LAST_AUTO_BACKUP_NAME, fileName)
            .apply()
    }

    fun markTodoDoneLocally(ctx: Context, id: String) {
        val p = prefs(ctx)
        val set = p.getStringSet(KEY_COMPLETED_IDS, emptySet())!!.toMutableSet()
        set.add(id)
        p.edit().putStringSet(KEY_COMPLETED_IDS, set).apply()
    }

    fun isTodoDoneLocally(ctx: Context, id: String): Boolean {
        return prefs(ctx).getStringSet(KEY_COMPLETED_IDS, emptySet())!!.contains(id)
    }

    fun setTodoSnoozedDateLocally(ctx: Context, id: String, dateStr: String) {
        val p = prefs(ctx)
        val map = try { JSONObject(p.getString(KEY_SNOOZED_DATES, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        map.put(id, dateStr)
        p.edit().putString(KEY_SNOOZED_DATES, map.toString()).apply()
    }

    private fun readSnoozedDates(ctx: Context): JSONObject =
        try { JSONObject(prefs(ctx).getString(KEY_SNOOZED_DATES, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    private fun readPendingActionsArray(ctx: Context): JSONArray =
        try { JSONArray(prefs(ctx).getString(KEY_PENDING_ACTIONS, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }

    fun enqueueAction(ctx: Context, action: JSONObject) {
        val arr = readPendingActionsArray(ctx)
        arr.put(action)
        prefs(ctx).edit().putString(KEY_PENDING_ACTIONS, arr.toString()).apply()
    }

    fun consumePendingActions(ctx: Context): String {
        val p = prefs(ctx)
        val raw = p.getString(KEY_PENDING_ACTIONS, "[]") ?: "[]"
        p.edit()
            .putString(KEY_PENDING_ACTIONS, "[]")
            .remove(KEY_COMPLETED_IDS)
            .remove(KEY_SNOOZED_DATES)
            .apply()
        return raw
    }

    fun computeDueSummary(ctx: Context, dateStr: String = todayStr()): DueSummary {
        val p = prefs(ctx)
        val raw = p.getString(KEY_SNAPSHOT, null)
            ?: return DueSummary(dateStr, 0, 0, 0, 0, 0)
        val obj = try { JSONObject(raw) } catch (e: Exception) {
            return DueSummary(dateStr, 0, 0, 0, 0, 0)
        }
        val completedIds = p.getStringSet(KEY_COMPLETED_IDS, emptySet()) ?: emptySet()
        val snoozedDates = readSnoozedDates(ctx)

        var ordersDue = 0
        var bookingsDue = 0
        var paymentsDue = 0
        var todosDue = 0
        var overdue = 0

        obj.optJSONArray("orders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val dt = arr.optJSONObject(i)?.optString("nextDate", "") ?: ""
                if (dt.isNotEmpty() && dt <= dateStr) {
                    ordersDue++
                    if (dt < dateStr) overdue++
                }
            }
        }
        obj.optJSONArray("bookings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val dt = arr.optJSONObject(i)?.optString("nextDate", "") ?: ""
                if (dt.isNotEmpty() && dt <= dateStr) {
                    bookingsDue++
                    if (dt < dateStr) overdue++
                }
            }
        }
        obj.optJSONArray("payments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val dt = arr.optJSONObject(i)?.optString("nextDate", "") ?: ""
                if (dt.isNotEmpty() && dt <= dateStr) {
                    paymentsDue++
                    if (dt < dateStr) overdue++
                }
            }
        }
        obj.optJSONArray("todos")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val id = t.optString("id", "")
                if (id.isNotEmpty() && id in completedIds) continue
                val dt = if (id.isNotEmpty() && snoozedDates.has(id)) {
                    snoozedDates.optString(id, "")
                } else {
                    t.optString("due", "")
                }
                if (dt.isNotEmpty() && dt <= dateStr) {
                    todosDue++
                    if (dt < dateStr) overdue++
                }
            }
        }

        return DueSummary(dateStr, ordersDue, bookingsDue, paymentsDue, todosDue, overdue)
    }

    fun formatDigestHeadline(s: DueSummary): String {
        val parts = ArrayList<String>()
        val fu = s.followUpsDue
        if (fu > 0) parts.add("$fu follow-up${if (fu == 1) "" else "s"}")
        if (s.paymentsDue > 0) parts.add("${s.paymentsDue} payment${if (s.paymentsDue == 1) "" else "s"}")
        return if (parts.isEmpty()) "All caught up today" else "${parts.joinToString(", ")} due today"
    }

    fun formatDigestDetails(s: DueSummary): String {
        val items = ArrayList<String>()
        if (s.ordersDue > 0) items.add("${s.ordersDue} order${if (s.ordersDue == 1) "" else "s"}")
        if (s.bookingsDue > 0) items.add("${s.bookingsDue} booking${if (s.bookingsDue == 1) "" else "s"}")
        if (s.paymentsDue > 0) items.add("${s.paymentsDue} payment${if (s.paymentsDue == 1) "" else "s"}")
        if (s.todosDue > 0) items.add("${s.todosDue} to-do${if (s.todosDue == 1) "" else "s"}")
        val base = if (items.isEmpty()) "No pending follow-ups or payments due today." else items.joinToString(" · ")
        return if (s.overdueTotal > 0) "$base (${s.overdueTotal} overdue)" else base
    }
}
