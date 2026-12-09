package org.opensleep.app.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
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
import org.opensleep.app.domain.engine.SleepDebtEngine
import java.time.LocalDate
import java.time.ZoneOffset

internal class InMemorySleepRecordStore(
    initialLegacyDemoIds: Set<Long> = emptySet()
) : SleepRecordStore {
    private var legacyDemoIds = initialLegacyDemoIds
    private val profileFlow = MutableStateFlow<UserSleepProfileEntity?>(UserSleepProfileEntity())
    private val snapshotsFlow = MutableStateFlow<Map<Long, DailySleepDebtSnapshotEntity>>(emptyMap())
    private val sessionsFlow = MutableStateFlow<List<SleepSessionEntity>>(emptyList())
    private val notesFlow = MutableStateFlow<List<SleepNoteEntity>>(emptyList())

    private val epochsBySession = mutableMapOf<Long, MutableList<SleepEpochEntity>>()
    private val soundsBySession = mutableMapOf<Long, MutableList<SoundEventEntity>>()
    private val moodsBySession = mutableMapOf<Long, MoodEntryEntity>()
    private val dreamsBySession = mutableMapOf<Long, DreamJournalEntity>()
    private val notesBySession = mutableMapOf<Long, MutableSet<Long>>()
    private val alarmsFlow = MutableStateFlow<List<AlarmConfigEntity>>(emptyList())
    private var nextSessionId = 1L
    private var nextEpochId = 1L
    private var nextSoundId = 1L
    private var nextNoteId = 1L
    private var nextAlarmId = 1L

    override suspend fun ensureLegacyDemoBackfill() {
        if (legacyDemoIds.isEmpty()) return
        val ids = legacyDemoIds
        legacyDemoIds = emptySet()
        sessionsFlow.value = sessionsFlow.value.map { s ->
            if (s.id in ids) s.copy(isDemo = true) else s
        }
    }

    override fun observeProfile(): Flow<UserSleepProfileEntity?> = profileFlow
    override suspend fun getProfile(): UserSleepProfileEntity? = profileFlow.value
    override suspend fun upsertProfile(profile: UserSleepProfileEntity) {
        profileFlow.value = profile
    }

    override fun observeLatestDebtSnapshot(): Flow<DailySleepDebtSnapshotEntity?> =
        snapshotsFlow.map { it.values.maxByOrNull { s -> s.dateEpochDay } }

    override fun observeSnapshotsInRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): Flow<List<DailySleepDebtSnapshotEntity>> =
        snapshotsFlow.map { map ->
            map.values
                .filter { it.dateEpochDay in startEpochDay..endEpochDay }
                .sortedBy { it.dateEpochDay }
        }

    override suspend fun upsertSnapshots(snapshots: List<DailySleepDebtSnapshotEntity>) {
        val next = snapshotsFlow.value.toMutableMap()
        snapshots.forEach { next[it.dateEpochDay] = it }
        snapshotsFlow.value = next
    }

    override fun observeAllSessions(): Flow<List<SleepSessionEntity>> = sessionsFlow

    override fun observeSessionsInRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): Flow<List<SleepSessionEntity>> =
        sessionsFlow.map { list ->
            list.filter { it.referenceDateEpochDay in startEpochDay..endEpochDay }
                .sortedBy { it.startTimeMs }
        }

    override suspend fun getSessionsInRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): List<SleepSessionEntity> =
        sessionsFlow.value
            .filter { it.referenceDateEpochDay in startEpochDay..endEpochDay }
            .sortedBy { it.startTimeMs }

    override suspend fun getSessionById(sessionId: Long): SleepSessionEntity? =
        sessionsFlow.value.firstOrNull { it.id == sessionId }

    override suspend fun insertSession(session: SleepSessionEntity): Long {
        val id = if (session.id > 0L) {
            nextSessionId = maxOf(nextSessionId, session.id + 1)
            session.id
        } else {
            nextSessionId++
        }
        val stored = session.copy(id = id)
        sessionsFlow.value = sessionsFlow.value.filterNot { it.id == id } + stored
        return id
    }

    override suspend fun updateSession(session: SleepSessionEntity) {
        sessionsFlow.value = sessionsFlow.value.map { if (it.id == session.id) session else it }
    }

    override suspend fun deleteSession(session: SleepSessionEntity) {
        sessionsFlow.value = sessionsFlow.value.filterNot { it.id == session.id }
        epochsBySession.remove(session.id)
        soundsBySession.remove(session.id)
        moodsBySession.remove(session.id)
        dreamsBySession.remove(session.id)
        notesBySession.remove(session.id)
    }

    override suspend fun insertEpochs(epochs: List<SleepEpochEntity>) {
        epochs.groupBy { it.sessionId }.forEach { (sid, list) ->
            val target = epochsBySession.getOrPut(sid) { mutableListOf() }
            list.forEach { ep ->
                val stored = if (ep.id > 0L) {
                    nextEpochId = maxOf(nextEpochId, ep.id + 1)
                    ep
                } else {
                    ep.copy(id = nextEpochId++)
                }
                val idx = target.indexOfFirst { it.id == stored.id }
                if (idx >= 0) target[idx] = stored else target.add(stored)
            }
        }
    }

    override suspend fun getEpochsForSession(sessionId: Long): List<SleepEpochEntity> =
        epochsBySession[sessionId].orEmpty().sortedBy { it.timestampMs }

    override suspend fun insertSoundEvents(events: List<SoundEventEntity>) {
        events.groupBy { it.sessionId }.forEach { (sid, list) ->
            val target = soundsBySession.getOrPut(sid) { mutableListOf() }
            list.forEach { ev ->
                val stored = if (ev.id > 0L) {
                    nextSoundId = maxOf(nextSoundId, ev.id + 1)
                    ev
                } else {
                    ev.copy(id = nextSoundId++)
                }
                val idx = target.indexOfFirst { it.id == stored.id }
                if (idx >= 0) target[idx] = stored else target.add(stored)
            }
        }
    }

    override suspend fun getSoundEventsForSession(sessionId: Long): List<SoundEventEntity> =
        soundsBySession[sessionId].orEmpty().sortedBy { it.offsetSeconds }

    override suspend fun getSoundEventsForSessions(sessionIds: List<Long>): List<SoundEventEntity> =
        sessionIds.flatMap { soundsBySession[it].orEmpty() }.sortedBy { it.offsetSeconds }

    override fun observeSoundEventsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<SoundEventEntity>> =
        sessionsFlow.map { sessions ->
            val ids = sessions
                .filter { it.referenceDateEpochDay in startEpochDay..endEpochDay }
                .map { it.id }
            ids.flatMap { soundsBySession[it].orEmpty() }.sortedBy { it.offsetSeconds }
        }

    override suspend fun deleteSoundEventsBeforeDay(minEpochDay: Long): Int {
        val expiredIds = sessionsFlow.value
            .filter { it.referenceDateEpochDay < minEpochDay }
            .map { it.id }
            .toSet()
        var removed = 0
        expiredIds.forEach { sid ->
            removed += soundsBySession.remove(sid)?.size ?: 0
        }
        return removed
    }

    override fun observeAllNotes(): Flow<List<SleepNoteEntity>> = notesFlow

    override fun observeAllSessionNoteCrossRefs(): Flow<List<SessionNoteCrossRef>> =
        sessionsFlow.map {
            notesBySession.flatMap { (sid, nids) -> nids.map { nid -> SessionNoteCrossRef(sid, nid) } }
        }

    fun seedNotes(notes: List<SleepNoteEntity>) {
        notesFlow.value = notes
    }

    override suspend fun attachNoteToSession(crossRef: SessionNoteCrossRef) {
        notesBySession.getOrPut(crossRef.sessionId) { mutableSetOf() }.add(crossRef.noteId)
    }

    fun getAttachedNoteIds(sessionId: Long): Set<Long> = notesBySession[sessionId].orEmpty()

    override suspend fun insertMood(mood: MoodEntryEntity): Long {
        mood.sessionId?.let { moodsBySession[it] = mood }
        return 1L
    }

    override suspend fun getMoodsInRange(startEpochDay: Long, endEpochDay: Long): List<MoodEntryEntity> =
        moodsBySession.values.filter { it.dateEpochDay in startEpochDay..endEpochDay }

    override fun observeMoodsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<MoodEntryEntity>> =
        sessionsFlow.map { moodsBySession.values.filter { it.dateEpochDay in startEpochDay..endEpochDay } }

    override suspend fun getMoodForSession(sessionId: Long): MoodEntryEntity? = moodsBySession[sessionId]

    override suspend fun insertDream(dream: DreamJournalEntity): Long {
        dream.sessionId?.let { dreamsBySession[it] = dream }
        return 1L
    }

    override suspend fun getDreamForSession(sessionId: Long): DreamJournalEntity? = dreamsBySession[sessionId]

    override fun observeAllDreams(): Flow<List<DreamJournalEntity>> =
        sessionsFlow.map { dreamsBySession.values.sortedByDescending { it.createdAtMs } }

    fun getAlarms(): List<AlarmConfigEntity> = alarmsFlow.value
    fun seedAlarms(alarms: List<AlarmConfigEntity>) { alarmsFlow.value = alarms }

    override suspend fun readRealBackupSnapshot(): BackupRecordSnapshot {
        ensureLegacyDemoBackfill()
        val profile = profileFlow.value ?: UserSleepProfileEntity()
        val realSessions = sessionsFlow.value.filter { !it.isIncomplete && !it.isDemo }
        val noteNameById = notesFlow.value.associate { it.id to it.name }
        val bundles = realSessions.map { s ->
            val attachedNames = notesBySession[s.id].orEmpty().mapNotNull { noteNameById[it] }
            BackupSessionBundle(
                session = s,
                epochs = getEpochsForSession(s.id),
                soundEvents = getSoundEventsForSession(s.id),
                mood = getMoodForSession(s.id),
                dream = getDreamForSession(s.id),
                noteNames = attachedNames
            )
        }
        return BackupRecordSnapshot(profile, bundles, notesFlow.value, alarmsFlow.value)
    }

    override suspend fun importBackupTransaction(
        profile: BackupProfileData,
        bundles: List<BackupSessionBundle>,
        notes: List<SleepNoteEntity>,
        alarms: List<AlarmConfigEntity>
    ): Pair<Int, Long> {
        val current = profileFlow.value ?: UserSleepProfileEntity()
        profileFlow.value = current.copy(
            ageGroup = profile.ageGroup,
            targetSleepNeedMinutes = profile.targetSleepNeedMinutes,
            calibratedSleepNeedMinutes = profile.calibratedSleepNeedMinutes,
            autoCalibrateEnabled = profile.autoCalibrateEnabled,
            typicalWakeMinutesOfDay = profile.typicalWakeMinutesOfDay
        )
        val noteIdByName = notesFlow.value.associate { it.name to it.id }.toMutableMap()
        val updatedNotes = notesFlow.value.toMutableList()
        notes.forEach { n ->
            if (n.name !in noteIdByName) {
                val id = nextNoteId++
                noteIdByName[n.name] = id
                updatedNotes.add(n.copy(id = id))
            }
        }
        notesFlow.value = updatedNotes

        val existingAlarms = alarmsFlow.value.toMutableList()
        alarms.forEach { incoming ->
            val dup = existingAlarms.any {
                it.hour == incoming.hour &&
                    it.minute == incoming.minute &&
                    it.daysOfWeekBitmask == incoming.daysOfWeekBitmask &&
                    it.label == incoming.label
            }
            if (!dup) {
                existingAlarms.add(incoming.copy(id = nextAlarmId++))
            }
        }
        alarmsFlow.value = existingAlarms

        var maxEpochDay = 0L
        var imported = 0
        bundles.forEach { bundle ->
            val s = bundle.session
            if (s.referenceDateEpochDay > maxEpochDay) maxEpochDay = s.referenceDateEpochDay
            val exists = sessionsFlow.value.any {
                it.startTimeMs == s.startTimeMs && it.sessionType == s.sessionType
            }
            if (!exists) {
                val newId = insertSession(s.copy(id = 0L, isIncomplete = false, isDemo = false))
                if (bundle.epochs.isNotEmpty()) {
                    insertEpochs(bundle.epochs.map { it.copy(id = 0L, sessionId = newId) })
                }
                if (bundle.soundEvents.isNotEmpty()) {
                    insertSoundEvents(bundle.soundEvents.map { it.copy(id = 0L, sessionId = newId) })
                }
                bundle.mood?.let { insertMood(it.copy(id = 0L, sessionId = newId)) }
                bundle.dream?.let { insertDream(it.copy(id = 0L, sessionId = newId)) }
                bundle.noteNames.forEach { noteName ->
                    val nid = noteIdByName[noteName] ?: run {
                        val id = nextNoteId++
                        noteIdByName[noteName] = id
                        notesFlow.value = notesFlow.value + SleepNoteEntity(id = id, name = noteName, iconKey = "tag")
                        id
                    }
                    notesBySession.getOrPut(newId) { mutableSetOf() }.add(nid)
                }
                imported++
            }
        }
        return imported to maxEpochDay
    }
}

class SleepRecordTest {

    @Test
    fun `legacy datastore demo ids are backfilled once and excluded from debt and backups`() = runTest {
        val store = InMemorySleepRecordStore(initialLegacyDemoIds = setOf(1L))
        val day = 20_000L
        store.insertSession(
            SleepSessionEntity(
                id = 1L,
                referenceDateEpochDay = day,
                sessionType = SessionType.NIGHT,
                trackingMode = TrackingMode.MANUAL,
                startTimeMs = 1_000L,
                endTimeMs = 1_000L + 360 * 60_000L,
                asleepTimeMs = 1_000L,
                wakeUpTimeMs = 1_000L + 360 * 60_000L,
                zoneOffsetSeconds = 0,
                sleepDurationMs = 360 * 60_000L,
                isDemo = false
            )
        )
        val repo = SleepRecordRepository(store, SleepDebtEngine())

        val realSessions = repo.getRecentRealSessions(day - 7, day)
        assertTrue(realSessions.isEmpty())
        assertTrue(repo.getSessionById(1L)?.isDemo == true)

        val debt = repo.observeDebtAnalysis(day).first()
        assertEquals(0, debt.cumulativeDebtMinutes)

        val backup = repo.readRealBackupSnapshot()
        assertTrue(backup.sessions.isEmpty())
    }

    @Test
    fun `manual and demo logging recalculates debt and excludes demo sessions automatically`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        val day = 20_100L

        // Real 6h session -> creates 120m debt (8h target - 6h)
        val realId = repo.logManualSession(
            epochDay = day,
            bedHour = 0,
            bedMinute = 0,
            wakeHour = 6,
            wakeMinute = 0,
            wakeMode = WakeMode.HARD_ALARM,
            generateDemoStages = false,
            zoneId = ZoneOffset.UTC
        )
        assertNotNull(realId)
        assertFalse(repo.getSessionById(realId!!)!!.isDemo)
        assertEquals(120, repo.observeDebtAnalysis(day).first().cumulativeDebtMinutes)

        // Demo session on previous day must not alter debt or appear in real backup
        val demoId = repo.logManualSession(
            epochDay = day - 1,
            bedHour = 1,
            bedMinute = 0,
            wakeHour = 5,
            wakeMinute = 0,
            wakeMode = WakeMode.HARD_ALARM,
            generateDemoStages = true,
            zoneId = ZoneOffset.UTC
        )
        assertNotNull(demoId)
        assertTrue(repo.getSessionById(demoId!!)!!.isDemo)
        assertTrue(repo.getEpochsForSession(demoId).isNotEmpty())
        assertEquals(120, repo.observeDebtAnalysis(day).first().cumulativeDebtMinutes)

        val backup = repo.readRealBackupSnapshot()
        assertEquals(1, backup.sessions.size)
        assertEquals(realId, backup.sessions.single().session.id)
    }

    @Test
    fun `check-in, sleep need update, and deletion automatically keep sleep debt snapshots in sync`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        val day = LocalDate.now().toEpochDay()

        val sid = repo.logManualSession(
            epochDay = day,
            bedHour = 0,
            bedMinute = 0,
            wakeHour = 6,
            wakeMinute = 0,
            wakeMode = WakeMode.NATURAL_NO_ALARM,
            generateDemoStages = false,
            zoneId = ZoneOffset.UTC
        )!!
        assertEquals(120, repo.getLatestDebtMinutes())

        repo.submitMorningCheckIn(
            sessionId = sid,
            energyScore = 5,
            selectedNoteIds = setOf(1L, 4L),
            dreamContent = "Flew over mountains",
            nowMs = 999L
        )
        assertEquals(5, repo.getSessionById(sid)?.sleepRating)
        assertEquals(setOf(1L, 4L), store.getAttachedNoteIds(sid))
        assertEquals("Flew over mountains", store.getDreamForSession(sid)?.content)

        // Lower target need to 7h (420m): 6h sleep now only creates 60m debt
        repo.toggleAutoCalibrate(enabled = false, todayEpochDay = day)
        repo.updateTargetSleepNeed(minutes = 420, todayEpochDay = day)
        assertEquals(60, repo.getLatestDebtMinutes())

        // Delete session -> debt returns to 0
        repo.deleteSession(repo.getSessionById(sid)!!)
        assertEquals(0, repo.getLatestDebtMinutes())
    }

    @Test
    fun `legacy backup import deduplicates by startTime and sessionType and marks sessions real`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        val day = 20_300L
        val session = SleepSessionEntity(
            referenceDateEpochDay = day,
            sessionType = SessionType.NIGHT,
            trackingMode = TrackingMode.PASSIVE,
            startTimeMs = 10_000L,
            endTimeMs = 10_000L + 360 * 60_000L,
            asleepTimeMs = 10_000L,
            wakeUpTimeMs = 10_000L + 360 * 60_000L,
            zoneOffsetSeconds = 0,
            sleepDurationMs = 360 * 60_000L,
            isDemo = true // even if a bundle had isDemo=true, import forces isDemo=false
        )
        val profileData = BackupProfileData(
            ageGroup = org.opensleep.app.data.local.db.AgeGroup.ADULT,
            targetSleepNeedMinutes = 480,
            calibratedSleepNeedMinutes = 480,
            autoCalibrateEnabled = false,
            typicalWakeMinutesOfDay = 420
        )

        val firstCount = repo.importBackupSnapshot(
            profileData,
            listOf(BackupSessionBundle(session, emptyList(), emptyList(), null, null))
        )
        val secondCount = repo.importBackupSnapshot(
            profileData,
            listOf(BackupSessionBundle(session, emptyList(), emptyList(), null, null))
        )

        assertEquals(1, firstCount)
        assertEquals(0, secondCount)
        val imported = repo.getRecentRealSessions(day - 1, day + 1).single()
        assertFalse(imported.isDemo)
        assertEquals(120, repo.observeDebtAnalysis(day).first().cumulativeDebtMinutes)
    }
}
