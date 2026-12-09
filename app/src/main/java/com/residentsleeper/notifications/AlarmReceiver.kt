package com.residentsleeper.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.residentsleeper.MainActivity
import com.residentsleeper.R
import com.residentsleeper.data.local.AppDatabase
import com.residentsleeper.data.model.AppNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alertType = intent.getStringExtra(BabyAlarmScheduler.EXTRA_ALERT_TYPE) ?: return
        createNotificationChannel(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "notifications")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val (defaultTitle, defaultMessage, notifId) = when (alertType) {
            BabyAlarmScheduler.ALERT_TYPE_WAKE_WINDOW -> Triple(
                context.getString(R.string.notif_wake_window_title),
                context.getString(R.string.notif_wake_window_body),
                1001
            )
            BabyAlarmScheduler.ALERT_TYPE_NAP_CAP -> Triple(
                context.getString(R.string.notif_nap_cap_title),
                context.getString(R.string.notif_nap_cap_body),
                1004
            )
            BabyAlarmScheduler.ALERT_TYPE_FEEDING -> Triple(
                context.getString(R.string.notif_feeding_title),
                context.getString(R.string.notif_feeding_body),
                1002
            )
            BabyAlarmScheduler.ALERT_TYPE_TEST -> Triple(
                context.getString(R.string.notif_test_title),
                context.getString(R.string.notif_test_body),
                1003
            )
            else -> return
        }

        val title = intent.getStringExtra(BabyAlarmScheduler.EXTRA_ALERT_TITLE) ?: defaultTitle
        val message = intent.getStringExtra(BabyAlarmScheduler.EXTRA_ALERT_BODY) ?: defaultMessage

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(notifId, notification)

        // Store notification for the 24-hour Notification Centre
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val appNotif = AppNotification(
                    title = title,
                    message = message,
                    type = alertType,
                    timestamp = System.currentTimeMillis(),
                    isRead = false
                )
                db.appNotificationDao().insert(appNotif)
                // Clean up notifications older than 24 hours
                val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
                db.appNotificationDao().deleteOlderThan(cutoff)
            } catch (e: Exception) {
                // Log or ignore gracefully
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = context.getString(R.string.notif_channel_alerts)
            val descriptionText = context.getString(R.string.notif_channel_alerts_desc)
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
                enableVibration(true)
            }
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "baby_cycle_alerts_channel"
    }
}
