package com.nexa.demo.health

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.nexa.demo.MainActivity
import com.nexa.demo.R

/**
 * Local offline BroadcastReceiver for confirmed Medicine Companion reminders.
 */
class MedicationReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val medId = intent.getStringExtra(EXTRA_MED_ID) ?: "med_reminder"
        val title = intent.getStringExtra(EXTRA_MED_TITLE)?.takeIf { it.isNotBlank() }
            ?: "Medication Reminder"
        val body = intent.getStringExtra(EXTRA_MED_BODY)?.takeIf { it.isNotBlank() }
            ?: "Check your confirmed Medicine Companion schedule."

        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Medicine Companion Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Offline reminders for user-confirmed prescription schedules"
            }
            mgr.createNotificationChannel(channel)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            medId.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sym_stethoscope)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        mgr.notify(medId.hashCode(), notification)
    }

    companion object {
        const val CHANNEL_ID = "swasthpass_med_reminders"
        const val EXTRA_MED_ID = "extra_med_id"
        const val EXTRA_MED_TITLE = "extra_med_title"
        const val EXTRA_MED_BODY = "extra_med_body"
    }
}
