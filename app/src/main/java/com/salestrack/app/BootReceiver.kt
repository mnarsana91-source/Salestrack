package com.salestrack.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Re-creates alarms after a reboot, app update or time change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.scheduleAll(context, fireMissed = true)
    }
}
