package com.salestrack.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Re-creates alarms (reminders, daily digest, weekly auto-backup) and refreshes the widget. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.ensureChannel(context)
        ReminderScheduler.scheduleAll(context, fireMissed = true)
        DigestScheduler.scheduleNext(context)
        AutoBackupManager.scheduleNextWeekly(context)
        SalesTrackWidgetProvider.updateAll(context)
    }
}
