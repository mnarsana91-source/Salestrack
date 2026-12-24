package com.salestrack.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val title = intent.getStringExtra("title") ?: "Reminder"
        val body = intent.getStringExtra("body") ?: ""
        val at = intent.getLongExtra("at", 0L)
        when (intent.action) {
            ReminderScheduler.ACTION_DONE -> ReminderScheduler.handleDoneAction(context, id, at)
            ReminderScheduler.ACTION_SNOOZE -> ReminderScheduler.handleSnoozeAction(context, id, title, body)
            else -> ReminderScheduler.show(context, id, title, body, at)
        }
    }
}
