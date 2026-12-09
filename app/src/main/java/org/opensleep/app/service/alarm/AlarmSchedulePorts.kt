package org.opensleep.app.service.alarm

import kotlinx.coroutines.flow.Flow
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity

interface AlarmClockPort {
    fun canScheduleExact(): Boolean
    fun scheduleHardAlarm(alarmId: Long, triggerTimeMs: Long, isSnooze: Boolean)
    fun scheduleSmartWindow(alarmId: Long, smartStartMs: Long)
    fun cancelAlarm(alarmId: Long)
    fun cancelSmartWindow(alarmId: Long)
    fun scheduleBedtimeReminder(triggerTimeMs: Long, bedtimeLabel: String)
    fun cancelBedtimeReminder()
    fun scheduleCaffeineCutoffReminder(triggerTimeMs: Long, bedtimeLabel: String)
    fun cancelCaffeineCutoffReminder()
}

interface AlarmConfigStore {
    fun observeAlarms(): Flow<List<AlarmConfigEntity>>
    suspend fun getEnabledAlarms(): List<AlarmConfigEntity>
    suspend fun getAlarmById(alarmId: Long): AlarmConfigEntity?
    suspend fun upsertAlarm(alarm: AlarmConfigEntity): Long
    suspend fun deleteAlarm(alarm: AlarmConfigEntity)
}
