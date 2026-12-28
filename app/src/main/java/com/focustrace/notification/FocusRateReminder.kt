package com.focustrace.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.focustrace.MainActivity
import com.focustrace.R
import com.focustrace.focus.FocusRateClaim

internal class FocusRateReminder(private val context: Context) {
    fun post(claim: FocusRateClaim) {
        try { postIfAllowed(claim) } catch (_: SecurityException) { /* Keep the on-screen warning. */ }
    }

    private fun postIfAllowed(claim: FocusRateClaim) {
        if (!claim.shouldRemind || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val channel = if (claim.soundEnabled) "focus_rate_sound" else "focus_rate_silent"
        val manager = context.getSystemService(NotificationManager::class.java)
        val sound = if (claim.soundEnabled) RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) else null
        manager.createNotificationChannel(NotificationChannel(channel,
            if (claim.soundEnabled) "专注率提醒" else "静音专注率提醒",
            if (claim.soundEnabled) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "每 9 分钟检查专注率，低于目标时提醒"
            setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build())
            if (!claim.soundEnabled) enableVibration(false)
        })
        val open = PendingIntent.getActivity(context, 1003,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alert = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_focus)
            .setContentTitle("专注率低于目标")
            .setContentText("本轮专注率 ${claim.sample.percent}% · 目标 ${claim.threshold}%")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(!claim.soundEnabled)
            .build()
        manager.notify(1003, alert)
    }
}
