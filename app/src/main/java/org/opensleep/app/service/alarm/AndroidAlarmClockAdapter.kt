package org.opensleep.app.service.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import org.opensleep.app.ui.MainActivity
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidAlarmClockAdapter @Inject constructor(
    @ApplicationContext private val context: Context
) : AlarmClockPort {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    override fun canScheduleExact(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun scheduleHardAlarm(alarmId: Long, triggerTimeMs: Long, isSnooze: Boolean) {
        val pendingIntent = buildAlarmPendingIntent(alarmId, AlarmContract.ACTION_TRIGGER_HARD_ALARM, isSnooze)
        val info = AlarmManager.AlarmClockInfo(triggerTimeMs, buildShowAlarmPendingIntent())
        if (canScheduleExact()) {
            alarmManager.setAlarmClock(info, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, pendingIntent)
        }
    }

    override fun scheduleSmartWindow(alarmId: Long, smartStartMs: Long) {
        val smartPendingIntent = buildAlarmPendingIntent(alarmId, AlarmContract.ACTION_ENTER_SMART_WINDOW, isSnooze = false)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, smartStartMs, smartPendingIntent)
        }
    }

    override fun cancelAlarm(alarmId: Long) {
        alarmManager.cancel(buildAlarmPendingIntent(alarmId, AlarmContract.ACTION_TRIGGER_HARD_ALARM, isSnooze = false))
        cancelSmartWindow(alarmId)
    }

    override fun cancelSmartWindow(alarmId: Long) {
        alarmManager.cancel(buildAlarmPendingIntent(alarmId, AlarmContract.ACTION_ENTER_SMART_WINDOW, isSnooze = false))
    }

    override fun scheduleBedtimeReminder(triggerTimeMs: Long, bedtimeLabel: String) {
        val pi = buildReminderPendingIntent(bedtimeLabel)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, pi)
        }
    }

    override fun cancelBedtimeReminder() {
        alarmManager.cancel(buildReminderPendingIntent("22:30"))
    }

    override fun scheduleCaffeineCutoffReminder(triggerTimeMs: Long, bedtimeLabel: String) {
        val pi = buildCaffeinePendingIntent(bedtimeLabel)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, pi)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTimeMs, pi)
        }
    }

    override fun cancelCaffeineCutoffReminder() {
        alarmManager.cancel(buildCaffeinePendingIntent("22:30"))
    }

    private fun buildAlarmPendingIntent(alarmId: Long, action: String, isSnooze: Boolean): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = action
            putExtra(AlarmContract.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmContract.EXTRA_IS_SNOOZE, isSnooze)
        }
        val requestCode = (alarmId.toInt() * 10) + if (action == AlarmContract.ACTION_ENTER_SMART_WINDOW) 1 else 0
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildReminderPendingIntent(bedtimeLabel: String): PendingIntent {
        val intent = Intent(context, BedtimeReminderReceiver::class.java).apply {
            action = AlarmContract.ACTION_BEDTIME_REMINDER
            putExtra(AlarmContract.EXTRA_BEDTIME_LABEL, bedtimeLabel)
        }
        return PendingIntent.getBroadcast(
            context,
            REMINDER_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildCaffeinePendingIntent(bedtimeLabel: String): PendingIntent {
        val intent = Intent(context, BedtimeReminderReceiver::class.java).apply {
            action = AlarmContract.ACTION_CAFFEINE_CUTOFF
            putExtra(AlarmContract.EXTRA_CAFFEINE_LABEL, bedtimeLabel)
        }
        return PendingIntent.getBroadcast(
            context,
            CAFFEINE_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildShowAlarmPendingIntent(): PendingIntent {
        val showIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            SHOW_ALARM_REQUEST_CODE,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val REMINDER_REQUEST_CODE = 7701
        private const val SHOW_ALARM_REQUEST_CODE = 7702
        private const val CAFFEINE_REQUEST_CODE = 7703
    }
}
