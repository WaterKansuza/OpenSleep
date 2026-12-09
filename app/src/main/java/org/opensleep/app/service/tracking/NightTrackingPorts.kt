package org.opensleep.app.service.tracking

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import org.opensleep.app.service.alarm.AlarmContract
import org.opensleep.app.service.alarm.AlarmRingingService
import org.opensleep.app.service.alarm.SleepScheduleManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

interface TrackingClock {
    fun nowMs(): Long
    fun todayEpochDay(): Long
    fun zoneOffsetSeconds(epochMs: Long): Int
    suspend fun delayMs(ms: Long)
}

interface AlarmTriggerPort {
    fun triggerAlarm(alarmId: Long, label: String? = null)
    fun cancelAlarm(alarmId: Long)
}

@Singleton
class SystemTrackingClock @Inject constructor() : TrackingClock {
    override fun nowMs(): Long = System.currentTimeMillis()
    override fun todayEpochDay(): Long = LocalDate.now().toEpochDay()
    override fun zoneOffsetSeconds(epochMs: Long): Int =
        ZoneId.systemDefault().rules.getOffset(Instant.ofEpochMilli(epochMs)).totalSeconds
    override suspend fun delayMs(ms: Long) = delay(ms)
}

@Singleton
class AndroidAlarmTriggerAdapter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sleepScheduleManager: SleepScheduleManager
) : AlarmTriggerPort {
    override fun triggerAlarm(alarmId: Long, label: String?) {
        val intent = Intent(context, AlarmRingingService::class.java).apply {
            action = AlarmRingingService.ACTION_START_RINGING
            putExtra(AlarmContract.EXTRA_ALARM_ID, alarmId)
            if (label != null) {
                putExtra(AlarmRingingService.EXTRA_ALARM_LABEL, label)
            }
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override fun cancelAlarm(alarmId: Long) {
        if (alarmId != -1L) {
            sleepScheduleManager.cancelAlarm(alarmId)
        }
    }
}
