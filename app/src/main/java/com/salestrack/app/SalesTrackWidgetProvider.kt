package com.salestrack.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Home screen widget showing today's due count across orders, bookings, payments, and to-dos.
 */
class SalesTrackWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    companion object {
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SalesTrackWidgetProvider::class.java))
            if (ids.isEmpty()) return
            for (id in ids) {
                updateWidget(ctx, mgr, id)
            }
        }

        private fun updateWidget(ctx: Context, mgr: AppWidgetManager, widgetId: Int) {
            val s = AppStateStore.computeDueSummary(ctx)
            val views = RemoteViews(ctx.packageName, R.layout.widget_salestrack)
            views.setTextViewText(R.id.widget_date, AppStateStore.shortDateLabel())
            views.setTextViewText(R.id.widget_total, s.totalDue.toString())
            views.setTextViewText(
                R.id.widget_headline,
                if (s.totalDue == 0) "All caught up!" else if (s.totalDue == 1) "item due today" else "items due today"
            )
            val subText = if (s.overdueTotal > 0) {
                "${s.overdueTotal} overdue · Tap to view"
            } else if (s.totalDue > 0) {
                "${s.followUpsDue} follow-up · ${s.paymentsDue} payment"
            } else {
                "Tap to open SalesTrack"
            }
            views.setTextViewText(R.id.widget_sub, subText)
            views.setTextViewText(R.id.widget_pill_orders, "${s.ordersDue} Ord")
            views.setTextViewText(R.id.widget_pill_bookings, "${s.bookingsDue} Bkg")
            views.setTextViewText(R.id.widget_pill_payments, "${s.paymentsDue} Pay")
            views.setTextViewText(R.id.widget_pill_todos, "${s.todosDue} Todo")

            val openIntent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("open_tab", "today")
            }
            val pi = PendingIntent.getActivity(
                ctx, widgetId, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            mgr.updateAppWidget(widgetId, views)
        }
    }
}
