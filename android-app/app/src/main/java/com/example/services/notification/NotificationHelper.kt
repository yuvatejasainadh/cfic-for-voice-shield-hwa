package com.example.services.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity

class NotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_ID_ALERTS = "voiceshield_alerts_channel"
        const val CHANNEL_ID_REALTIME = "voiceshield_realtime_channel"
        const val NOTIFICATION_ID_RISK = 1001
    }

    init {
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val alertsChannel = NotificationChannel(
                CHANNEL_ID_ALERTS,
                "VoiceShield Impersonation Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical alerts for detected synthetic voice and impersonation scams."
                enableVibration(true)
            }
            
            val realtimeChannel = NotificationChannel(
                CHANNEL_ID_REALTIME,
                "VoiceShield Active Protection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing notification when Voice Shield is protecting an active call."
                setShowBadge(false)
            }

            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(alertsChannel)
            manager.createNotificationChannel(realtimeChannel)
        }
    }

    fun getRealtimeNotificationBuilder(text: String): NotificationCompat.Builder {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent, 
            PendingIntent.FLAG_IMMUTABLE
        )
        
        return NotificationCompat.Builder(context, CHANNEL_ID_REALTIME)
            .setContentTitle("Voice Shield")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
    }

    fun updateRealtimeNotification(notificationId: Int, text: String, title: String = "Voice Shield") {
        val notification = getRealtimeNotificationBuilder(text)
            .setContentTitle(title)
            .build()
            
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, notification)
    }

    fun showRiskAlertNotification(reportId: String, riskScore: Int, riskTitle: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("EXTRA_REPORT_ID", reportId)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_ALERTS)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("⚠️ VoiceShield Warning ($riskScore/100)")
            .setContentText("High impersonation risk detected: $riskTitle. Tap to review safety guidance.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("VoiceShield detected characteristics associated with AI voice cloning and social engineering scam patterns. Do not transfer funds or share OTPs. Review the security analysis.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .addAction(
                android.R.drawable.ic_menu_view,
                "View Analysis",
                pendingIntent
            )
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(reportId.hashCode(), notification)
        } catch (_: SecurityException) {
            // Notifications permission not granted
        }
    }

    fun showAnalysisCompleteNotification(reportId: String, riskScore: Int, riskLevelString: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("EXTRA_REPORT_ID", reportId)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_ALERTS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Voice Shield Analysis Complete")
            .setContentText("Result: $riskLevelString • Risk Score: $riskScore. Tap to view report.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(reportId.hashCode(), notification)
        } catch (_: SecurityException) {
            // Notifications permission not granted
        }
    }
}
