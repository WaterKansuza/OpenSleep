package org.opensleep.app.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.SleepStage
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
import org.opensleep.app.domain.model.SleepDebtAnalysis
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Deep module owning all persistence for Sleep Sessions, Demo Sessions,
 * Sleep Need profile, check-ins, backups, and automatic Sleep Debt recalculation.
 */
@Singleton
class SleepRecordRepository(
    private val store: SleepRecordStore,
    private val engine: SleepDebtEngine,
    private val todayEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() }
) {
    @Inject
    constructor(
        store: SleepRecordStore,
        engine: SleepDebtEngine
    ) : this(
        store = store,
        engine = engine,
        todayEpochDayProvider = { LocalDate.now().toEpochDay() }
    )
    private val debtRecalculatedListeners = CopyOnWriteArrayList<suspend () -> Unit>()

    @Volatile
    var onDebtRecalculated: (suspend () -> Unit)? = null

    fun addOnDebtRecalculatedListener(listener: suspend () -> Unit) {
        if (!debtRecalculatedListeners.contains(listener)) {
            debtRecalculatedListeners.add(listener)
        }
    }

    fun observeProfile(): Flow<UserSleepProfileEntity> = flow {
        store.ensureLegacyDemoBackfill()
        emitAll(store.observeProfile().map { it ?: UserSleepProfileEntity() })
    }

    suspend fun getProfile(): UserSleepProfileEntity {
        store.ensureLegacyDemoBackfill()
        return store.getProfile() ?: UserSleepProfileEntity()
    }

    fun resolveActiveSleepNeedMinutes(profile: UserSleepProfileEntity?): Int {
        val p = profile ?: UserSleepProfileEntity()
        return if (p.autoCalibrateEnabled) p.calibratedSleepNeedMinutes else p.targetSleepNeedMinutes
    }

    fun observeLast14DaysSnapshots(
        todayEpochDay: Long = todayEpochDayProvider()
    ): Flow<List<DailySleepDebtSnapshotEntity>> =
        store.observeSnapshotsInRange(todayEpochDay - 13, todayEpochDay)

    suspend fun getLatestDebtMinutes(): Int =
        store.observeLatestDebtSnapshot().firstOrNull()?.cumulativeDebtMinutes ?: 0

    fun observeDebtAnalysis(
        todayEpochDay: Long = todayEpochDayProvider()
    ): Flow<SleepDebtAnalysis> = flow {
        store.ensureLegacyDemoBackfill()
        val lookbackStart = todayEpochDay - (SleepDebtEngine.WINDOW_DAYS - 1)
        emitAll(
            combine(
                store.observeProfile(),
                store.observeSessionsInRange(lookbackStart, todayEpochDay)
            ) { profileOrNull, sessions ->
                val profile = profileOrNull ?: UserSleepProfileEntity()
                val realSessions = sessions.filter { !it.isDemo }
                val aggregates = realSessions
                    .groupBy { it.referenceDateEpochDay }
                    .mapValues { (day, list) -> engine.aggregateSessionsForDay(day, list) }
                engine.analyzeSleepDebtForDay(todayEpochDay, profile, aggregates)
            }
        )
    }

    fun observeSessionsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<SleepSessionEntity>> = flow {
        store.ensureLegacyDemoBackfill()
        emitAll(store.observeSessionsInRange(startEpochDay, endEpochDay))
    }

    fun observeRecentRealSessions(startEpochDay: Long, endEpochDay: Long): Flow<List<SleepSessionEntity>> = flow {
        store.ensureLegacyDemoBackfill()
        emitAll(
            store.observeSessionsInRange(startEpochDay, endEpochDay).map { list ->
                list.filter { !it.isDemo }
            }
        )
    }

    suspend fun getRecentRealSessions(startEpochDay: Long, endEpochDay: Long): List<SleepSessionEntity> {
        store.ensureLegacyDemoBackfill()
        return store.getSessionsInRange(startEpochDay, endEpochDay).filter { !it.isDemo }
    }

    fun observeAllNotes(): Flow<List<SleepNoteEntity>> = store.observeAllNotes()

    fun observeAllSessionNoteCrossRefs(): Flow<List<SessionNoteCrossRef>> =
        store.observeAllSessionNoteCrossRefs()

    fun observeAllDreams(): Flow<List<DreamJournalEntity>> = store.observeAllDreams()

    fun observeMoodsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<MoodEntryEntity>> =
        store.observeMoodsInRange(startEpochDay, endEpochDay)

    fun observeSoundEventsInRange(startEpochDay: Long, endEpochDay: Long): Flow<List<SoundEventEntity>> =
        store.observeSoundEventsInRange(startEpochDay, endEpochDay)

    suspend fun getSessionById(sessionId: Long): SleepSessionEntity? {
        store.ensureLegacyDemoBackfill()
        return store.getSessionById(sessionId)
    }

    suspend fun getEpochsForSession(sessionId: Long): List<SleepEpochEntity> =
        store.getEpochsForSession(sessionId)

    suspend fun getSoundEventsForSession(sessionId: Long): List<SoundEventEntity> =
        store.getSoundEventsForSession(sessionId)

    suspend fun getSoundEventsBySession(sessionIds: List<Long>): Map<Long, List<SoundEventEntity>> =
        store.getSoundEventsForSessions(sessionIds).groupBy { it.sessionId }

    suspend fun getMoodsInRange(startEpochDay: Long, endEpochDay: Long): List<MoodEntryEntity> =
        store.getMoodsInRange(startEpochDay, endEpochDay)

    suspend fun insertInitialSession(session: SleepSessionEntity): Long {
        store.ensureLegacyDemoBackfill()
        return store.insertSession(session)
    }

    suspend fun appendTrackingBatch(
        epochs: List<SleepEpochEntity>,
        sounds: List<SoundEventEntity>
    ) {
        if (epochs.isNotEmpty()) store.insertEpochs(epochs)
        if (sounds.isNotEmpty()) store.insertSoundEvents(sounds)
    }

    suspend fun completeTrackedSession(
        completedSession: SleepSessionEntity,
        postProcessedEpochs: List<SleepEpochEntity>,
        soundRetentionDays: Int,
        todayEpochDay: Long = completedSession.referenceDateEpochDay
    ) {
        store.ensureLegacyDemoBackfill()
        if (postProcessedEpochs.isNotEmpty()) {
            store.insertEpochs(postProcessedEpochs)
        }
        val quality = engine.computeSessionQualityFactor(completedSession)
        store.updateSession(completedSession.copy(sleepQualityFactor = quality, isIncomplete = false))
        recalculateAfterSessionChange(todayEpochDay)
        if (soundRetentionDays > 0) {
            store.deleteSoundEventsBeforeDay(todayEpochDay - soundRetentionDays)
        }
    }

    suspend fun logManualSession(
        epochDay: Long,
        bedHour: Int,
        bedMinute: Int,
        wakeHour: Int,
        wakeMinute: Int,
        wakeMode: WakeMode,
        generateDemoStages: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        store.ensureLegacyDemoBackfill()
        val safeBedHour = bedHour.coerceIn(0, 23)
        val safeBedMin = bedMinute.coerceIn(0, 59)
        val safeWakeHour = wakeHour.coerceIn(0, 23)
        val safeWakeMin = wakeMinute.coerceIn(0, 59)

        val bedTotalMin = safeBedHour * 60 + safeBedMin
        val wakeTotalMin = safeWakeHour * 60 + safeWakeMin
        val sleepMinutes = (((wakeTotalMin - bedTotalMin) % 1440) + 1440) % 1440
        if (sleepMinutes <= 0) return null

        val wakeInstant = LocalDate.ofEpochDay(epochDay)
            .atTime(safeWakeHour, safeWakeMin)
            .atZone(zoneId)
            .toInstant()
        val wakeMs = wakeInstant.toEpochMilli()
        val sleepMs = sleepMinutes * 60_000L
        val startMs = wakeMs - sleepMs
        val offsetSec = zoneId.rules.getOffset(wakeInstant).totalSeconds
        val wakeReferenceEpochDay = wakeInstant.atZone(zoneId).toLocalDate().toEpochDay()

        val awakeMs = if (generateDemoStages) (sleepMs * 0.04).toLong() else 0L
        val remMs = if (generateDemoStages) (sleepMs * 0.22).toLong() else 0L
        val deepMs = if (generateDemoStages) (sleepMs * 0.22).toLong() else 0L
        val coreMs = sleepMs - remMs - deepMs

        val sessionId = store.insertSession(
            SleepSessionEntity(
                referenceDateEpochDay = wakeReferenceEpochDay,
                sessionType = SessionType.NIGHT,
                trackingMode = TrackingMode.MANUAL,
                wakeMode = wakeMode,
                startTimeMs = startMs,
                endTimeMs = wakeMs,
                asleepTimeMs = startMs,
                wakeUpTimeMs = wakeMs,
                zoneOffsetSeconds = offsetSec,
                awakeDurationMs = awakeMs,
                sleepDurationMs = sleepMs,
                lightSleepMs = coreMs,
                deepSleepMs = deepMs,
                remSleepMs = remMs,
                microAwakeningsCount = if (generateDemoStages) 2 else 0,
                sleepRating = 4,
                isIncomplete = false,
                isDemo = generateDemoStages
            )
        )

        if (generateDemoStages) {
            val totalEpochs = (sleepMinutes * 2).coerceAtLeast(10)
            val epochs = (0 until totalEpochs).map { idx ->
                val cyclePos = (idx % 180) / 180f
                val stage = when {
                    idx < 4 -> SleepStage.AWAKE
                    cyclePos in 0.15f..0.40f -> SleepStage.DEEP
                    cyclePos in 0.72f..0.92f -> SleepStage.REM
                    cyclePos > 0.96f && Random.nextFloat() < 0.35f -> SleepStage.AWAKE
                    else -> SleepStage.LIGHT
                }
                SleepEpochEntity(
                    sessionId = sessionId,
                    timestampMs = startMs + idx * 30_000L,
                    stage = stage,
                    motionIntensity = if (stage == SleepStage.AWAKE) 0.4f else 0.02f,
                    breathingRateBpm = if (stage == SleepStage.DEEP) 12.2f else 15.0f
                )
            }
            store.insertEpochs(epochs)
        }

        recalculateAfterSessionChange(epochDay)
        return sessionId
    }

    suspend fun submitQuickFeeling(
        sessionId: Long,
        energyScore: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        store.ensureLegacyDemoBackfill()
        val session = store.getSessionById(sessionId) ?: return
        store.updateSession(session.copy(sleepRating = energyScore))
        store.insertMood(
            MoodEntryEntity(
                sessionId = sessionId,
                dateEpochDay = session.referenceDateEpochDay,
                morningEnergyScore = energyScore,
                moodLabel = if (energyScore >= 4) "Khỏe khoắn" else "Vẫn mệt",
                createdAtMs = nowMs
            )
        )
        recalculateAfterSessionChange(session.referenceDateEpochDay)
    }

    suspend fun submitMorningCheckIn(
        sessionId: Long,
        energyScore: Int,
        selectedNoteIds: Set<Long>,
        dreamContent: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        store.ensureLegacyDemoBackfill()
        val session = store.getSessionById(sessionId) ?: return
        store.updateSession(session.copy(sleepRating = energyScore))
        store.insertMood(
            MoodEntryEntity(
                sessionId = sessionId,
                dateEpochDay = session.referenceDateEpochDay,
                morningEnergyScore = energyScore,
                moodLabel = when (energyScore) {
                    5 -> "Rất tỉnh táo"
                    4 -> "Khỏe khoắn"
                    3 -> "Bình thường"
                    2 -> "Hơi uể oải"
                    else -> "Kiệt sức"
                },
                createdAtMs = nowMs
            )
        )
        selectedNoteIds.forEach { noteId ->
            store.attachNoteToSession(SessionNoteCrossRef(sessionId, noteId))
        }
        if (dreamContent.isNotBlank()) {
            store.insertDream(
                DreamJournalEntity(
                    sessionId = sessionId,
                    dateEpochDay = session.referenceDateEpochDay,
                    content = dreamContent.trim(),
                    createdAtMs = nowMs
                )
            )
        }
        recalculateAfterSessionChange(session.referenceDateEpochDay)
    }

    suspend fun deleteSession(session: SleepSessionEntity) {
        store.ensureLegacyDemoBackfill()
        store.deleteSession(session)
        recalculateAfterSessionChange(session.referenceDateEpochDay)
    }

    suspend fun updateTargetSleepNeed(
        minutes: Int,
        todayEpochDay: Long = todayEpochDayProvider()
    ) {
        store.ensureLegacyDemoBackfill()
        val cur = store.getProfile() ?: UserSleepProfileEntity()
        store.upsertProfile(cur.copy(targetSleepNeedMinutes = minutes))
        recalculateAfterSessionChange(todayEpochDay)
    }

    suspend fun toggleAutoCalibrate(
        enabled: Boolean,
        todayEpochDay: Long = todayEpochDayProvider()
    ) {
        store.ensureLegacyDemoBackfill()
        val cur = store.getProfile() ?: UserSleepProfileEntity()
        store.upsertProfile(cur.copy(autoCalibrateEnabled = enabled))
        recalculateAfterSessionChange(todayEpochDay)
    }

    suspend fun updateSonarHardwareSupported(supported: Boolean) {
        store.ensureLegacyDemoBackfill()
        val cur = store.getProfile() ?: UserSleepProfileEntity()
        store.upsertProfile(cur.copy(sonarHardwareSupported = supported))
    }

    suspend fun pruneOldSoundEvents(
        retentionDays: Int,
        todayEpochDay: Long = todayEpochDayProvider()
    ): Int {
        if (retentionDays <= 0) return 0
        return store.deleteSoundEventsBeforeDay(todayEpochDay - retentionDays)
    }

    suspend fun readRealBackupSnapshot(): BackupRecordSnapshot =
        store.readRealBackupSnapshot()

    suspend fun importBackupSnapshot(
        profile: BackupProfileData,
        bundles: List<BackupSessionBundle>,
        notes: List<SleepNoteEntity> = emptyList(),
        alarms: List<AlarmConfigEntity> = emptyList()
    ): Int {
        store.ensureLegacyDemoBackfill()
        val (importedCount, maxEpochDay) = store.importBackupTransaction(profile, bundles, notes, alarms)
        if (maxEpochDay > 0L) {
            recalculateAfterSessionChange(maxEpochDay)
        }
        return importedCount
    }

    suspend fun recalculateAfterSessionChange(
        referenceEpochDay: Long,
        currentEpochDay: Long = todayEpochDayProvider(),
        nowMs: Long = System.currentTimeMillis()
    ) {
        store.ensureLegacyDemoBackfill()
        val currentProfile = store.getProfile() ?: UserSleepProfileEntity()
        val calibrationStart = referenceEpochDay - 21
        val sessions21Days = store.getSessionsInRange(calibrationStart, referenceEpochDay)
            .filter { !it.isDemo }
        val moods21Days = store.getMoodsInRange(calibrationStart, referenceEpochDay)

        val nightSessions = sessions21Days.filter {
            it.sessionType == SessionType.NIGHT && !it.isIncomplete
        }
        val updatedWakeMin = if (nightSessions.isNotEmpty()) {
            val wakeMins = nightSessions.takeLast(7).map { s ->
                val offset = ZoneOffset.ofTotalSeconds(s.zoneOffsetSeconds)
                val localWake = Instant.ofEpochMilli(s.wakeUpTimeMs).atOffset(offset).toLocalTime()
                localWake.hour * 60 + localWake.minute
            }
            circularMeanMinutes(wakeMins)
        } else {
            currentProfile.typicalWakeMinutesOfDay
        }

        val updatedCalibratedNeed = if (currentProfile.autoCalibrateEnabled) {
            engine.autoCalibrateSleepNeed(
                currentNeedMinutes = currentProfile.calibratedSleepNeedMinutes,
                recentSessions = sessions21Days,
                recentMoods = moods21Days
            )
        } else {
            currentProfile.calibratedSleepNeedMinutes
        }

        val newProfile = currentProfile.copy(
            typicalWakeMinutesOfDay = updatedWakeMin,
            calibratedSleepNeedMinutes = updatedCalibratedNeed
        )
        store.upsertProfile(newProfile)

        val today = maxOf(currentEpochDay, referenceEpochDay)
        val fetchStart = today - 28
        val allRealSessions = store.getSessionsInRange(fetchStart, today)
            .filter { !it.isDemo }
        val aggregates = allRealSessions.groupBy { it.referenceDateEpochDay }.mapValues { (day, list) ->
            engine.aggregateSessionsForDay(day, list)
        }

        val snapshotsToSave = ((today - 13)..today).map { day ->
            val analysis = engine.analyzeSleepDebtForDay(day, newProfile, aggregates)
            DailySleepDebtSnapshotEntity(
                dateEpochDay = day,
                sleepNeedMinutes = analysis.activeSleepNeedMinutes,
                nightSleepMinutes = analysis.nightSleepMinutes,
                napSleepMinutes = analysis.napSleepMinutes,
                effectiveSleepMinutes = analysis.effectiveSleepMinutes,
                dailyDeltaMinutes = analysis.dailyDeltaMinutes,
                cumulativeDebtMinutes = analysis.cumulativeDebtMinutes,
                debtStatusLevel = analysis.statusLevel,
                updatedAtMs = nowMs
            )
        }
        store.upsertSnapshots(snapshotsToSave)
        onDebtRecalculated?.invoke()
        debtRecalculatedListeners.forEach { it.invoke() }
    }

    private fun circularMeanMinutes(minutesList: List<Int>): Int {
        if (minutesList.isEmpty()) return 0
        var sinSum = 0.0
        var cosSum = 0.0
        for (m in minutesList) {
            val rad = (m.toDouble() / 1440.0) * 2.0 * PI
            sinSum += sin(rad)
            cosSum += cos(rad)
        }
        var angle = atan2(sinSum / minutesList.size, cosSum / minutesList.size)
        if (angle < 0.0) angle += 2.0 * PI
        return (((angle / (2.0 * PI)) * 1440.0).roundToInt() % 1440 + 1440) % 1440
    }
}
