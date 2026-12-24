package com.salestrack.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Calendar

/**
 * Handles the daily morning digest notification and weekly auto-backup schedule.
 */
class DigestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DAILY_DIGEST -> {
                if (AppStateStore.isDigestEnabled(context)) {
                    DigestScheduler.showDigest(context, forceShow = false)
                    DigestScheduler.scheduleNext(context)
                }
                SalesTrackWidgetProvider.updateAll(context)
            }
            ACTION_WEEKLY_BACKUP -> {
                if (AppStateStore.isAutoBackupEnabled(context)) {
                    AutoBackupManager.runIfDue(context, notifyUser = true)
                    AutoBackupManager.scheduleNextWeekly(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_DAILY_DIGEST = "com.salestrack.app.DAILY_DIGEST"
        const val ACTION_WEEKLY_BACKUP = "com.salestrack.app.WEEKLY_BACKUP"
    }
}

object DigestScheduler {
    private const val REQ_DIGEST = 9001
    private const val NOTIF_ID = 9001

    private fun pendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, DigestReceiver::class.java).apply {
            action = DigestReceiver.ACTION_DAILY_DIGEST
        }
        return PendingIntent.getBroadcast(
            ctx, REQ_DIGEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(ctx)
        am.cancel(pi)
        pi.cancel()
    }

    fun scheduleNext(ctx: Context) {
        if (!AppStateStore.isDigestEnabled(ctx)) {
            cancel(ctx)
            return
        }
        val parts = AppStateStore.getDigestTime(ctx).split(":")
        val hour = (parts.getOrNull(0)?.toIntOrNull() ?: 9).coerceIn(0, 23)
        val minute = (parts.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 59)

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 1000L) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(ctx)
        try {
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        }
    }

    fun showDigest(ctx: Context, forceShow: Boolean) {
        val summary = AppStateStore.computeDueSummary(ctx)
        if (!forceShow && summary.totalDue <= 0) return

        ReminderScheduler.ensureChannel(ctx)
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "today")
        }
        val tap = PendingIntent.getActivity(
            ctx, REQ_DIGEST, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = AppStateStore.formatDigestHeadline(summary)
        val body = AppStateStore.formatDigestDetails(summary)
        val n = NotificationCompat.Builder(ctx, ReminderScheduler.DIGEST_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        try {
            if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n)
            }
        } catch (e: SecurityException) {
            // permission denied
        }
    }
}
