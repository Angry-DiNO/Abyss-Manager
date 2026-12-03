package com.abyss.manager.upload

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.abyss.manager.MainActivity

object Notifier {
    const val CHANNEL_PROGRESS = "uploads_progress"
    const val CHANNEL_RESULT = "uploads_result"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Upload progress", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, "Upload results", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun progress(context: Context, name: String, percent: Int): android.app.Notification =
        NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Uploading to Abyss.to")
            .setContentText(name)
            .setProgress(100, percent.coerceIn(0, 100), percent <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(context))
            .build()

    fun notifyProgress(context: Context, notifId: Int, name: String, percent: Int) {
        post(context, notifId, progress(context, name, percent))
    }

    fun result(context: Context, notifId: Int, name: String, success: Boolean, message: String?) {
        val n = NotificationCompat.Builder(context, CHANNEL_RESULT)
            .setSmallIcon(
                if (success) android.R.drawable.stat_sys_upload_done else android.R.drawable.stat_notify_error
            )
            .setContentTitle(if (success) "Upload complete" else "Upload failed")
            .setContentText(if (success) name else "$name: ${message ?: "Unknown error"}")
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        post(context, notifId + 1_000_000, n)
    }

    private fun post(context: Context, id: Int, n: android.app.Notification) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (allowed) {
            try {
                NotificationManagerCompat.from(context).notify(id, n)
            } catch (e: SecurityException) {
                // Permission revoked at runtime: ignore, progress is still visible in-app.
            }
        }
    }
}
