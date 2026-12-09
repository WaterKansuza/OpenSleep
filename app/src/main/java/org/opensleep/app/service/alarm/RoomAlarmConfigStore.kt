package org.opensleep.app.service.alarm

import kotlinx.coroutines.flow.Flow
import org.opensleep.app.data.local.db.dao.AlarmDao
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomAlarmConfigStore @Inject constructor(
    private val alarmDao: AlarmDao
) : AlarmConfigStore {
    override fun observeAlarms(): Flow<List<AlarmConfigEntity>> = alarmDao.observeAlarms()
    override suspend fun getEnabledAlarms(): List<AlarmConfigEntity> = alarmDao.getEnabledAlarms()
    override suspend fun getAlarmById(alarmId: Long): AlarmConfigEntity? = alarmDao.getAlarmById(alarmId)
    override suspend fun upsertAlarm(alarm: AlarmConfigEntity): Long = alarmDao.upsertAlarm(alarm)
    override suspend fun deleteAlarm(alarm: AlarmConfigEntity) = alarmDao.deleteAlarm(alarm)
}
