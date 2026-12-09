package org.opensleep.app.service.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.opensleep.app.R
import org.opensleep.app.ui.MainActivity
import javax.inject.Inject

@AndroidEntryPoint
class BedtimeReminderReceiver : BroadcastReceiver() {

    @Inject lateinit var sleepScheduleManager: SleepScheduleManager

    companion object {
        private const val TAG = "BedtimeReminderReceiver"
        private const val CHANNEL_ID = "opensleep_bedtime_reminder"
        private const val NOTIFICATION_ID = 3001
        private const val CAFFEINE_NOTIFICATION_ID = 3002
        private const val SNOOZE_REQ_CODE = 3015
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmContract.ACTION_BEDTIME_REMINDER -> {
                val bedtimeLabel = intent.getStringExtra(AlarmContract.EXTRA_BEDTIME_LABEL)
                    ?: context.getString(R.string.notif_upcoming_fallback)
                showWindDownNotification(context, bedtimeLabel)

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        sleepScheduleManager.syncBedtimeReminder(forNextDay = true)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed to reschedule next-day bedtime reminder", t)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            AlarmContract.ACTION_SNOOZE_WIND_DOWN -> {
                context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        sleepScheduleManager.scheduleWindDownSnooze(snoozeMinutes = 15)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed to snooze wind-down reminder", t)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            AlarmContract.ACTION_CAFFEINE_CUTOFF -> {
                val bedtimeLabel = intent.getStringExtra(AlarmContract.EXTRA_CAFFEINE_LABEL)
                    ?: context.getString(R.string.notif_upcoming_fallback)
                showCaffeineCutoffNotification(context, bedtimeLabel)

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        sleepScheduleManager.syncCaffeineCutoffReminder(forNextDay = true)
                    } catch (t: Throwable) {
                        Log.w(TAG, "Failed to reschedule next-day caffeine reminder", t)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private fun ensureChannel(context: Context): NotificationManager {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_winddown_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        return manager
    }

    private fun buildOpenAppPendingIntent(context: Context, reqCode: Int): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showWindDownNotification(context: Context, bedtimeLabel: String) {
        val manager = ensureChannel(context)
        val openPi = buildOpenAppPendingIntent(context, 0)
        val snoozeIntent = Intent(context, BedtimeReminderReceiver::class.java).apply {
            action = AlarmContract.ACTION_SNOOZE_WIND_DOWN
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            SNOOZE_REQ_CODE,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notif_winddown_title, bedtimeLabel))
            .setContentText(context.getString(R.string.notif_winddown_body))
            .setContentIntent(openPi)
            .addAction(0, context.getString(R.string.notif_winddown_snooze_15m), snoozePi)
            .setAutoCancel(true)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun showCaffeineCutoffNotification(context: Context, bedtimeLabel: String) {
        val manager = ensureChannel(context)
        val openPi = buildOpenAppPendingIntent(context, 1)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.notif_caffeine_title))
            .setContentText(context.getString(R.string.notif_caffeine_body, bedtimeLabel))
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()

        manager.notify(CAFFEINE_NOTIFICATION_ID, notification)
    }
}
