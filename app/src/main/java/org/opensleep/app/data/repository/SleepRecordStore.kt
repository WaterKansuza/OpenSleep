package org.opensleep.app.data.repository

import kotlinx.coroutines.flow.Flow
import org.opensleep.app.data.local.db.AgeGroup
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.local.db.entity.DailySleepDebtSnapshotEntity
import org.opensleep.app.data.local.db.entity.DreamJournalEntity
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SessionNoteCrossRef
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.data.local.db.entity.UserSleepProfileEntity

data class BackupProfileData(
    val ageGroup: AgeGroup,
    val targetSleepNeedMinutes: Int,
    val calibratedSleepNeedMinutes: Int,
    val autoCalibrateEnabled: Boolean,
    val typicalWakeMinutesOfDay: Int
)

data class BackupSessionBundle(
    val session: SleepSessionEntity,
    val epochs: List<SleepEpochEntity>,
    val soundEvents: List<SoundEventEntity>,
    val mood: MoodEntryEntity?,
    val dream: DreamJournalEntity?,
    val noteNames: List<String> = emptyList()
)

data class BackupRecordSnapshot(
    val profile: UserSleepProfileEntity,
    val sessions: List<BackupSessionBundle>,
    val notes: List<SleepNoteEntity> = emptyList(),
    val alarms: List<AlarmConfigEntity> = emptyList()
)

/**
 * Internal persistence seam for the SleepRecord module.
 * Production uses RoomSleepRecordStore; JVM tests use an in-memory adapter.
 */
interface SleepRecordStore {
    suspend fun ensureLegacyDemoBackfill()
    fun observeProfile(): Flow<UserSleepProfileEntity?>
    suspend fun getProfile(): UserSleepProfileEntity?
    suspend fun upsertProfile(profile: UserSleepProfileEntity)

    fun observeLatestDebtSnapshot(): Flow<DailySleepDebtSnapshotEntity?>
    fun observeSnapshotsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<DailySleepDebtSnapshotEntity>>
    suspend fun upsertSnapshots(snapshots: List<DailySleepDebtSnapshotEntity>)

    fun observeAllSessions(): Flow<List<SleepSessionEntity>>
    fun observeSessionsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<SleepSessionEntity>>
    suspend fun getSessionsInRange(startEpochDay: Long, endEpochDay: Long): List<SleepSessionEntity>
    suspend fun getSessionById(sessionId: Long): SleepSessionEntity?
    suspend fun insertSession(session: SleepSessionEntity): Long
    suspend fun updateSession(session: SleepSessionEntity)
    suspend fun deleteSession(session: SleepSessionEntity)

    suspend fun insertEpochs(epochs: List<SleepEpochEntity>)
    suspend fun getEpochsForSession(sessionId: Long): List<SleepEpochEntity>

    suspend fun insertSoundEvents(events: List<SoundEventEntity>)
    suspend fun getSoundEventsForSession(sessionId: Long): List<SoundEventEntity>
    suspend fun getSoundEventsForSessions(sessionIds: List<Long>): List<SoundEventEntity>
    fun observeSoundEventsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<SoundEventEntity>>
    suspend fun deleteSoundEventsBeforeDay(minEpochDay: Long): Int

    fun observeAllNotes(): Flow<List<SleepNoteEntity>>
    fun observeAllSessionNoteCrossRefs(): Flow<List<SessionNoteCrossRef>>
    suspend fun attachNoteToSession(crossRef: SessionNoteCrossRef)
    suspend fun insertMood(mood: MoodEntryEntity): Long
    suspend fun getMoodsInRange(startEpochDay: Long, endEpochDay: Long): List<MoodEntryEntity>
    fun observeMoodsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<MoodEntryEntity>>
    suspend fun getMoodForSession(sessionId: Long): MoodEntryEntity?
    suspend fun insertDream(dream: DreamJournalEntity): Long
    suspend fun getDreamForSession(sessionId: Long): DreamJournalEntity?
    fun observeAllDreams(): Flow<List<DreamJournalEntity>>

    suspend fun readRealBackupSnapshot(): BackupRecordSnapshot
    suspend fun importBackupTransaction(
        profile: BackupProfileData,
        bundles: List<BackupSessionBundle>,
        notes: List<SleepNoteEntity> = emptyList(),
        alarms: List<AlarmConfigEntity> = emptyList()
    ): Pair<Int, Long>
}
