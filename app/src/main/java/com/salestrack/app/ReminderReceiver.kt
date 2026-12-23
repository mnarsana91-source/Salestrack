package com.salestrack.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        ReminderScheduler.show(
            context,
            id,
            intent.getStringExtra("title") ?: "Reminder",
            intent.getStringExtra("body") ?: "",
            intent.getLongExtra("at", 0L)
        )
    }
}
