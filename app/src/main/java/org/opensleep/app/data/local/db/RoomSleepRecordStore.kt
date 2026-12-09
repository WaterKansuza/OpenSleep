package org.opensleep.app.data.local.db

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.opensleep.app.data.local.db.dao.AlarmDao
import org.opensleep.app.data.local.db.dao.SleepDebtDao
import org.opensleep.app.data.local.db.dao.SleepSessionDao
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
import org.opensleep.app.data.repository.BackupProfileData
import org.opensleep.app.data.repository.BackupRecordSnapshot
import org.opensleep.app.data.repository.BackupSessionBundle
import org.opensleep.app.data.repository.SleepRecordStore
import org.opensleep.app.data.repository.UserPreferencesRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomSleepRecordStore @Inject constructor(
    private val database: AppDatabase,
    private val sleepSessionDao: SleepSessionDao,
    private val sleepDebtDao: SleepDebtDao,
    private val alarmDao: AlarmDao,
    private val userPreferencesRepository: UserPreferencesRepository
) : SleepRecordStore {

    private val backfillMutex = Mutex()
    @Volatile
    private var backfillDone = false

    override suspend fun ensureLegacyDemoBackfill() {
        if (backfillDone) return
        backfillMutex.withLock {
            if (backfillDone) return
            val legacyIds = userPreferencesRepository.consumeLegacyDemoSessionIds()
            if (legacyIds.isNotEmpty()) {
                legacyIds.chunked(500).forEach { chunk ->
                    sleepSessionDao.markSessionsAsDemo(chunk)
                }
            }
            backfillDone = true
        }
    }

    override fun observeProfile(): Flow<UserSleepProfileEntity?> = sleepDebtDao.observeProfile()

    override suspend fun getProfile(): UserSleepProfileEntity? = sleepDebtDao.getProfile()

    override suspend fun upsertProfile(profile: UserSleepProfileEntity) {
        sleepDebtDao.upsertProfile(profile)
    }

    override fun observeLatestDebtSnapshot(): Flow<DailySleepDebtSnapshotEntity?> =
        sleepDebtDao.observeLatestDebtSnapshot()

    override fun observeSnapshotsInRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): Flow<List<DailySleepDebtSnapshotEntity>> =
        sleepDebtDao.observeSnapshotsInRange(startEpochDay, endEpochDay)

    override suspend fun upsertSnapshots(snapshots: List<DailySleepDebtSnapshotEntity>) {
        sleepDebtDao.upsertSnapshots(snapshots)
    }

    override fun observeAllSessions(): Flow<List<SleepSessionEntity>> =
        sleepSessionDao.observeAllSessions()

    override fun observeSessionsInRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): Flow<List<SleepSessionEntity>> =
        sleepSessionDao.observeSessionsInRange(startEpochDay, endEpochDay)

    override suspend fun getSessionsInRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): List<SleepSessionEntity> = sleepSessionDao.getSessionsInRange(startEpochDay, endEpochDay)

    override suspend fun getSessionById(sessionId: Long): SleepSessionEntity? =
        sleepSessionDao.getSessionById(sessionId)

    override suspend fun insertSession(session: SleepSessionEntity): Long =
        sleepSessionDao.insertSession(session)

    override suspend fun updateSession(session: SleepSessionEntity) {
        sleepSessionDao.updateSession(session)
    }

    override suspend fun deleteSession(session: SleepSessionEntity) {
        sleepSessionDao.deleteSession(session)
    }

    override suspend fun insertEpochs(epochs: List<SleepEpochEntity>) {
        if (epochs.isNotEmpty()) sleepSessionDao.insertEpochs(epochs)
    }

    override suspend fun getEpochsForSession(sessionId: Long): List<SleepEpochEntity> =
        sleepSessionDao.getEpochsForSession(sessionId)

    override suspend fun insertSoundEvents(events: List<SoundEventEntity>) {
        if (events.isNotEmpty()) sleepSessionDao.insertSoundEvents(events)
    }

    override suspend fun getSoundEventsForSession(sessionId: Long): List<SoundEventEntity> =
        sleepSessionDao.getSoundEventsForSession(sessionId)

    override suspend fun getSoundEventsForSessions(sessionIds: List<Long>): List<SoundEventEntity> {
        if (sessionIds.isEmpty()) return emptyList()
        return sessionIds.chunked(500).flatMap { chunk ->
            sleepSessionDao.getSoundEventsForSessions(chunk)
        }
    }

    override suspend fun deleteSoundEventsBeforeDay(minEpochDay: Long): Int =
        sleepSessionDao.deleteSoundEventsBeforeDay(minEpochDay)

    override fun observeSoundEventsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<SoundEventEntity>> =
        sleepSessionDao.observeSoundEventsInRange(startEpochDay, endEpochDay)

    override fun observeAllNotes(): Flow<List<SleepNoteEntity>> = sleepSessionDao.observeAllNotes()

    override fun observeAllSessionNoteCrossRefs(): Flow<List<SessionNoteCrossRef>> =
        sleepSessionDao.observeAllSessionNoteCrossRefs()

    override suspend fun attachNoteToSession(crossRef: SessionNoteCrossRef) {
        sleepSessionDao.attachNoteToSession(crossRef)
    }

    override suspend fun insertMood(mood: MoodEntryEntity): Long =
        sleepSessionDao.insertMood(mood)

    override suspend fun getMoodsInRange(startEpochDay: Long, endEpochDay: Long): List<MoodEntryEntity> =
        sleepSessionDao.getMoodsInRange(startEpochDay, endEpochDay)

    override fun observeMoodsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<MoodEntryEntity>> =
        sleepSessionDao.observeMoodsInRange(startEpochDay, endEpochDay)

    override suspend fun getMoodForSession(sessionId: Long): MoodEntryEntity? =
        sleepSessionDao.getMoodForSession(sessionId)

    override suspend fun insertDream(dream: DreamJournalEntity): Long =
        sleepSessionDao.insertDream(dream)

    override suspend fun getDreamForSession(sessionId: Long): DreamJournalEntity? =
        sleepSessionDao.getDreamForSession(sessionId)

    override fun observeAllDreams(): Flow<List<DreamJournalEntity>> =
        sleepSessionDao.observeAllDreams()

    override suspend fun readRealBackupSnapshot(): BackupRecordSnapshot {
        ensureLegacyDemoBackfill()
        val profile = sleepDebtDao.getProfile() ?: UserSleepProfileEntity()
        val realSessions = sleepSessionDao.observeAllSessions().first()
            .filter { !it.isIncomplete && !it.isDemo }
        val allNotes = sleepSessionDao.getAllNotes()
        val allAlarms = alarmDao.observeAlarms().first()
        val bundles = realSessions.map { session ->
            val attachedNames = sleepSessionDao.getNotesForSession(session.id).map { it.name }
            BackupSessionBundle(
                session = session,
                epochs = sleepSessionDao.getEpochsForSession(session.id),
                soundEvents = sleepSessionDao.getSoundEventsForSession(session.id),
                mood = sleepSessionDao.getMoodForSession(session.id),
                dream = sleepSessionDao.getDreamForSession(session.id),
                noteNames = attachedNames
            )
        }
        return BackupRecordSnapshot(
            profile = profile,
            sessions = bundles,
            notes = allNotes,
            alarms = allAlarms
        )
    }

    override suspend fun importBackupTransaction(
        profile: BackupProfileData,
        bundles: List<BackupSessionBundle>,
        notes: List<SleepNoteEntity>,
        alarms: List<AlarmConfigEntity>
    ): Pair<Int, Long> {
        var maxEpochDay = 0L
        var importedCount = 0
        database.withTransaction {
            val currentProfile = sleepDebtDao.getProfile() ?: UserSleepProfileEntity()
            sleepDebtDao.upsertProfile(
                currentProfile.copy(
                    ageGroup = profile.ageGroup,
                    targetSleepNeedMinutes = profile.targetSleepNeedMinutes,
                    calibratedSleepNeedMinutes = profile.calibratedSleepNeedMinutes,
                    autoCalibrateEnabled = profile.autoCalibrateEnabled,
                    typicalWakeMinutesOfDay = profile.typicalWakeMinutesOfDay
                )
            )
            val noteIdByName = sleepSessionDao.getAllNotes().associate { it.name to it.id }.toMutableMap()
            notes.forEach { note ->
                if (note.name !in noteIdByName) {
                    val insertedId = sleepSessionDao.insertNote(note.copy(id = 0L))
                    if (insertedId > 0L) {
                        noteIdByName[note.name] = insertedId
                    } else {
                        sleepSessionDao.getNoteByName(note.name)?.let { noteIdByName[it.name] = it.id }
                    }
                }
            }

            if (alarms.isNotEmpty()) {
                val existingAlarms = alarmDao.observeAlarms().first()
                alarms.forEach { incoming ->
                    val exists = existingAlarms.any {
                        it.hour == incoming.hour &&
                            it.minute == incoming.minute &&
                            it.daysOfWeekBitmask == incoming.daysOfWeekBitmask &&
                            it.label == incoming.label
                    }
                    if (!exists) {
                        alarmDao.upsertAlarm(incoming.copy(id = 0L))
                    }
                }
            }

            bundles.forEach { bundle ->
                val s = bundle.session
                if (s.referenceDateEpochDay > maxEpochDay) maxEpochDay = s.referenceDateEpochDay
                if (sleepSessionDao.countSessionsByStartAndType(s.startTimeMs, s.sessionType) == 0) {
                    val newSessionId = sleepSessionDao.insertSession(
                        s.copy(id = 0L, isIncomplete = false, isDemo = false)
                    )
                    if (bundle.epochs.isNotEmpty()) {
                        sleepSessionDao.insertEpochs(
                            bundle.epochs.map { it.copy(id = 0L, sessionId = newSessionId) }
                        )
                    }
                    if (bundle.soundEvents.isNotEmpty()) {
                        sleepSessionDao.insertSoundEvents(
                            bundle.soundEvents.map { it.copy(id = 0L, sessionId = newSessionId) }
                        )
                    }
                    bundle.mood?.let { m ->
                        sleepSessionDao.insertMood(m.copy(id = 0L, sessionId = newSessionId))
                    }
                    bundle.dream?.let { d ->
                        sleepSessionDao.insertDream(d.copy(id = 0L, sessionId = newSessionId))
                    }
                    bundle.noteNames.forEach { noteName ->
                        val noteId = noteIdByName[noteName]
                            ?: sleepSessionDao.getNoteByName(noteName)?.id
                            ?: sleepSessionDao.insertNote(
                                SleepNoteEntity(name = noteName, iconKey = "tag", isDefault = false)
                            ).takeIf { it > 0L }
                        if (noteId != null) {
                            noteIdByName[noteName] = noteId
                            sleepSessionDao.attachNoteToSession(SessionNoteCrossRef(newSessionId, noteId))
                        }
                    }
                    importedCount++
                }
            }
        }
        return importedCount to maxEpochDay
    }
}
