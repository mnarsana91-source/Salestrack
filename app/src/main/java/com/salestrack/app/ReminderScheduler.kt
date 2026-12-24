package com.salestrack.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Schedules to-do reminders with AlarmManager, with Done and Snooze 1 hour notification buttons.
 */
object ReminderScheduler {
    const val CHANNEL_ID = "todo_reminders"
    const val DIGEST_CHANNEL_ID = "daily_digest"
    const val BACKUP_CHANNEL_ID = "auto_backup"
    const val ACTION = "com.salestrack.app.REMINDER"
    const val ACTION_DONE = "com.salestrack.app.REMINDER_DONE"
    const val ACTION_SNOOZE = "com.salestrack.app.REMINDER_SNOOZE"
    private const val PREFS = "reminders"
    private const val KEY_LIST = "list"
    private const val KEY_FIRED = "fired"
    private const val MISSED_WINDOW_MS = 12L * 60 * 60 * 1000
    private const val SNOOZE_MS = 60L * 60 * 1000

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, "To-do reminders", NotificationManager.IMPORTANCE_HIGH)
                ch.description = "Reminders for your to-do list"
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(DIGEST_CHANNEL_ID) == null) {
                val ch = NotificationChannel(DIGEST_CHANNEL_ID, "Daily morning digest", NotificationManager.IMPORTANCE_HIGH)
                ch.description = "Daily summary of follow-ups, payments, and to-dos due today"
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(BACKUP_CHANNEL_ID) == null) {
                val ch = NotificationChannel(BACKUP_CHANNEL_ID, "Automatic backups", NotificationManager.IMPORTANCE_LOW)
                ch.description = "Confirmations when weekly automatic backups are saved"
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readList(ctx: Context): JSONArray =
        try { JSONArray(prefs(ctx).getString(KEY_LIST, "[]")) } catch (e: Exception) { JSONArray() }

    private fun firedSet(ctx: Context): MutableSet<String> =
        prefs(ctx).getStringSet(KEY_FIRED, emptySet())!!.toMutableSet()

    private fun firedKey(id: String, at: Long) = "$id@$at"

    fun replaceAll(ctx: Context, json: String) {
        val newList = try { JSONArray(json) } catch (e: Exception) { return }
        cancelAll(ctx)
        val keep = HashSet<String>()
        for (i in 0 until newList.length()) {
            val o = newList.getJSONObject(i)
            keep.add(firedKey(o.getString("id"), o.getLong("at")))
        }
        val fired = firedSet(ctx).filter { it in keep }.toSet()
        prefs(ctx).edit()
            .putString(KEY_LIST, newList.toString())
            .putStringSet(KEY_FIRED, fired)
            .apply()
        scheduleAll(ctx, fireMissed = false)
    }

    fun scheduleAll(ctx: Context, fireMissed: Boolean) {
        val list = readList(ctx)
        val now = System.currentTimeMillis()
        val fired = firedSet(ctx)
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val id = o.getString("id")
            if (AppStateStore.isTodoDoneLocally(ctx, id)) continue
            val at = o.getLong("at")
            val title = o.optString("title")
            val body = o.optString("body")
            if (at > now) {
                schedule(ctx, id, title, body, at)
            } else if (fireMissed && now - at <= MISSED_WINDOW_MS && firedKey(id, at) !in fired) {
                show(ctx, id, title, body, at)
            }
        }
    }

    private fun cancelAll(ctx: Context) {
        val list = readList(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        for (i in 0 until list.length()) {
            val id = list.getJSONObject(i).optString("id")
            if (id.isNotEmpty()) {
                val pi = pendingIntent(ctx, id, "", "", 0L)
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun cancelOne(ctx: Context, id: String) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(ctx, id, "", "", 0L)
        am.cancel(pi)
        pi.cancel()
    }

    private fun pendingIntent(ctx: Context, id: String, title: String, body: String, at: Long): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            action = ACTION
            data = Uri.parse("reminder://$id")
            putExtra("id", id)
            putExtra("title", title)
            putExtra("body", body)
            putExtra("at", at)
        }
        return PendingIntent.getBroadcast(
            ctx, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun actionPendingIntent(
        ctx: Context,
        actionName: String,
        id: String,
        title: String,
        body: String,
        at: Long
    ): PendingIntent {
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            action = actionName
            data = Uri.parse("reminder-action://$actionName/$id")
            putExtra("id", id)
            putExtra("title", title)
            putExtra("body", body)
            putExtra("at", at)
        }
        val reqCode = ("$actionName:$id").hashCode()
        return PendingIntent.getBroadcast(
            ctx, reqCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun schedule(ctx: Context, id: String, title: String, body: String, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(ctx, id, title, body, at)
        try {
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun scheduleTest(ctx: Context) {
        schedule(ctx, "test", "Test reminder", "Tap Done or Snooze 1h to try the buttons 🎉", System.currentTimeMillis() + 10_000)
    }

    fun handleDoneAction(ctx: Context, id: String, at: Long) {
        NotificationManagerCompat.from(ctx).cancel(id.hashCode())
        cancelOne(ctx, id)
        if (id != "test") {
            AppStateStore.markTodoDoneLocally(ctx, id)
            AppStateStore.enqueueAction(ctx, JSONObject().apply {
                put("type", "done")
                put("id", id)
                put("at", at)
            })
            val fired = firedSet(ctx)
            fired.add(firedKey(id, at))
            prefs(ctx).edit().putStringSet(KEY_FIRED, fired).apply()
            SalesTrackWidgetProvider.updateAll(ctx)
        }
    }

    fun handleSnoozeAction(ctx: Context, id: String, title: String, body: String) {
        NotificationManagerCompat.from(ctx).cancel(id.hashCode())
        val snoozeAt = System.currentTimeMillis() + SNOOZE_MS
        schedule(ctx, id, title, body, snoozeAt)
        if (id != "test") {
            AppStateStore.setTodoSnoozedDateLocally(ctx, id, AppStateStore.todayStr(snoozeAt))
            AppStateStore.enqueueAction(ctx, JSONObject().apply {
                put("type", "snooze")
                put("id", id)
                put("snoozeUntil", snoozeAt)
            })
            SalesTrackWidgetProvider.updateAll(ctx)
        }
    }

    fun show(ctx: Context, id: String, title: String, body: String, at: Long) {
        if (id != "test" && AppStateStore.isTodoDoneLocally(ctx, id)) return
        ensureChannel(ctx)
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "todo")
        }
        val tap = PendingIntent.getActivity(
            ctx, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val donePi = actionPendingIntent(ctx, ACTION_DONE, id, title, body, at)
        val snoozePi = actionPendingIntent(ctx, ACTION_SNOOZE, id, title, body, at)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title.ifBlank { "Reminder" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .addAction(0, "Done", donePi)
            .addAction(0, "Snooze 1h", snoozePi)
            .build()
        try {
            if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                NotificationManagerCompat.from(ctx).notify(id.hashCode(), n)
            }
        } catch (e: SecurityException) {
            // notification permission not granted
        }
        if (id != "test") {
            val fired = firedSet(ctx)
            fired.add(firedKey(id, at))
            prefs(ctx).edit().putStringSet(KEY_FIRED, fired).apply()
        }
    }
}
