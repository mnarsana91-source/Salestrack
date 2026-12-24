package com.salestrack.app

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File

/**
 * Keeps a local cached copy of the latest backup JSON and writes weekly auto-backups
 * to Downloads/SalesTrack (Android 10+ via MediaStore, no storage permission needed).
 */
object AutoBackupManager {
    private const val REQ_WEEKLY = 9002
    private const val NOTIF_ID = 9002
    private const val BACKUP_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    private const val DIR_NAME = "backups"
    private const val LATEST_FILE = "latest_backup.json"
    private const val DOWNLOAD_SUBDIR = "SalesTrack"

    private fun internalDir(ctx: Context): File {
        val dir = File(ctx.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun latestFile(ctx: Context): File = File(internalDir(ctx), LATEST_FILE)

    fun cacheLatestBackup(ctx: Context, json: String) {
        try {
            latestFile(ctx).writeText(json, Charsets.UTF_8)
        } catch (e: Exception) {
            // ignore write error
        }
    }

    fun hasMeaningfulData(json: String): Boolean {
        return try {
            val o = JSONObject(json)
            val total = (o.optJSONArray("dealers")?.length() ?: 0) +
                (o.optJSONArray("orders")?.length() ?: 0) +
                (o.optJSONArray("bookings")?.length() ?: 0) +
                (o.optJSONArray("payments")?.length() ?: 0) +
                (o.optJSONArray("todos")?.length() ?: 0)
            total > 0
        } catch (e: Exception) {
            false
        }
    }

    fun scheduleNextWeekly(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = weeklyPendingIntent(ctx)
        if (!AppStateStore.isAutoBackupEnabled(ctx)) {
            am.cancel(pi)
            pi.cancel()
            return
        }
        val last = AppStateStore.getLastAutoBackupAt(ctx)
        val nextAt = if (last > 0L) {
            maxOf(System.currentTimeMillis() + 60_000L, last + BACKUP_INTERVAL_MS)
        } else {
            System.currentTimeMillis() + BACKUP_INTERVAL_MS
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi)
        } catch (e: SecurityException) {
            // ignore
        }
    }

    private fun weeklyPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, DigestReceiver::class.java).apply {
            action = DigestReceiver.ACTION_WEEKLY_BACKUP
        }
        return PendingIntent.getBroadcast(
            ctx, REQ_WEEKLY, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun runIfDue(ctx: Context, notifyUser: Boolean): Boolean {
        if (!AppStateStore.isAutoBackupEnabled(ctx)) return false
        val last = AppStateStore.getLastAutoBackupAt(ctx)
        val now = System.currentTimeMillis()
        if (last > 0L && now - last < BACKUP_INTERVAL_MS) return false
        val file = latestFile(ctx)
        if (!file.exists()) return false
        val json = try { file.readText(Charsets.UTF_8) } catch (e: Exception) { return false }
        if (!hasMeaningfulData(json)) return false
        val res = saveToDownloads(ctx, json)
        if (res.optBoolean("ok")) {
            if (notifyUser) showBackupNotification(ctx, res.optString("fileName"))
            return true
        }
        return false
    }

    fun saveToDownloads(ctx: Context, jsonOverride: String? = null): JSONObject {
        val json = jsonOverride ?: run {
            val f = latestFile(ctx)
            if (f.exists()) f.readText(Charsets.UTF_8) else ""
        }
        if (json.isBlank()) {
            return JSONObject().put("ok", false).put("error", "No data available to back up yet")
        }
        val date = AppStateStore.todayStr()
        val fileName = "SalesTrack-autobackup-$date.json"
        return try {
            val locationLabel: String
            if (Build.VERSION.SDK_INT >= 29) {
                val resolver = ctx.contentResolver
                val relPath = "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR/"
                // Remove any previous same-day auto-backup we own so we don't accumulate duplicates
                try {
                    val sel = "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?"
                    resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, sel, arrayOf(fileName, relPath))
                } catch (_: Exception) {
                    // ignore if none or permission scoped
                }
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create Downloads file")
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Could not open Downloads stream")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                locationLabel = "Downloads/$DOWNLOAD_SUBDIR/$fileName"
            } else {
                val base = ctx.getExternalFilesDir("backups") ?: internalDir(ctx)
                if (!base.exists()) base.mkdirs()
                val outFile = File(base, fileName)
                outFile.writeText(json, Charsets.UTF_8)
                pruneOldFiles(base, keep = 8)
                locationLabel = "App Backups/$fileName"
            }
            AppStateStore.setLastAutoBackup(ctx, System.currentTimeMillis(), locationLabel)
            JSONObject()
                .put("ok", true)
                .put("fileName", fileName)
                .put("location", locationLabel)
                .put("timestamp", System.currentTimeMillis())
        } catch (e: Exception) {
            JSONObject()
                .put("ok", false)
                .put("error", e.localizedMessage ?: "Backup failed")
        }
    }

    private fun pruneOldFiles(dir: File, keep: Int) {
        val files = dir.listFiles { f -> f.name.startsWith("SalesTrack-autobackup-") && f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(keep).forEach { try { it.delete() } catch (_: Exception) {} }
    }

    fun getStatusJson(ctx: Context): String {
        val last = AppStateStore.getLastAutoBackupAt(ctx)
        return JSONObject()
            .put("enabled", AppStateStore.isAutoBackupEnabled(ctx))
            .put("lastAt", last)
            .put("lastLocation", AppStateStore.getLastAutoBackupName(ctx))
            .put("targetFolder", if (Build.VERSION.SDK_INT >= 29) "Downloads/$DOWNLOAD_SUBDIR" else "App Backups")
            .toString()
    }

    fun shareLatestBackup(activity: Activity, jsonOverride: String? = null): Boolean {
        val json = jsonOverride ?: run {
            val f = latestFile(activity)
            if (f.exists()) f.readText(Charsets.UTF_8) else ""
        }
        if (json.isBlank()) return false
        return try {
            val fileName = "SalesTrack-backup-${AppStateStore.todayStr()}.json"
            val outFile = File(internalDir(activity), fileName)
            outFile.writeText(json, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", outFile)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "SalesTrack Backup ${AppStateStore.todayStr()}")
                putExtra(Intent.EXTRA_TEXT, "SalesTrack JSON backup (${AppStateStore.todayStr()})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, "Share or Save Backup to Drive"))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun showBackupNotification(ctx: Context, fileName: String) {
        ReminderScheduler.ensureChannel(ctx)
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val tap = PendingIntent.getActivity(
            ctx, NOTIF_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val loc = if (Build.VERSION.SDK_INT >= 29) "Downloads/$DOWNLOAD_SUBDIR/$fileName" else fileName
        val n = NotificationCompat.Builder(ctx, ReminderScheduler.BACKUP_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Weekly backup saved")
            .setContentText("Saved to $loc")
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        try {
            if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n)
            }
        } catch (_: SecurityException) {
            // ignore
        }
    }
}
