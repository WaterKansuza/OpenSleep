package org.opensleep.app.domain.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.DebtStatusLevel
import org.opensleep.app.data.local.db.NoteImpactType
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SessionNoteCrossRef
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.UserSleepProfileEntity
import org.opensleep.app.data.repository.InMemorySleepRecordStore
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesSource
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.model.Chronotype
import org.opensleep.app.domain.model.CircadianPhase
import org.opensleep.app.domain.model.DailySleepAggregate
import org.opensleep.app.domain.model.SleepWarningType
import org.opensleep.app.service.alarm.AlarmClockPort
import org.opensleep.app.service.alarm.AlarmConfigStore
import org.opensleep.app.service.alarm.SleepScheduleManager
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

private class NoOpAlarmClockPort : AlarmClockPort {
    override fun canScheduleExact(): Boolean = true
    override fun scheduleHardAlarm(alarmId: Long, triggerTimeMs: Long, isSnooze: Boolean) = Unit
    override fun scheduleSmartWindow(alarmId: Long, smartStartMs: Long) = Unit
    override fun cancelAlarm(alarmId: Long) = Unit
    override fun cancelSmartWindow(alarmId: Long) = Unit
    override fun scheduleBedtimeReminder(triggerTimeMs: Long, bedtimeLabel: String) = Unit
    override fun cancelBedtimeReminder() = Unit
    override fun scheduleCaffeineCutoffReminder(triggerTimeMs: Long, bedtimeLabel: String) = Unit
    override fun cancelCaffeineCutoffReminder() = Unit
}

private class SimpleAlarmStore : AlarmConfigStore {
    private val flow = MutableStateFlow<List<AlarmConfigEntity>>(emptyList())
    override fun observeAlarms(): Flow<List<AlarmConfigEntity>> = flow
    override suspend fun getEnabledAlarms(): List<AlarmConfigEntity> = flow.value.filter { it.isEnabled }
    override suspend fun getAlarmById(alarmId: Long): AlarmConfigEntity? = flow.value.firstOrNull { it.id == alarmId }
    override suspend fun upsertAlarm(alarm: AlarmConfigEntity): Long = alarm.id.takeIf { it > 0L } ?: 1L
    override suspend fun deleteAlarm(alarm: AlarmConfigEntity) = Unit
}

private class SimplePrefsSource(
    private val state: UserPreferencesState = UserPreferencesState()
) : UserPreferencesSource {
    override val preferencesFlow: Flow<UserPreferencesState> = MutableStateFlow(state)
    override suspend fun getSnapshot(): UserPreferencesState = state
}

class NightOwlFeaturesTest {

    private val debtEngine = SleepDebtEngine()
    private val insightsEngine = SleepInsightsEngine()

    @Test
    fun `late wake time 22_30 wraps cleanly without negative values and circular wake mean handles midnight`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, debtEngine)
        val day = 20_500L

        // Night 1 wakes at 23:45 UTC; Night 2 wakes at 00:15 UTC -> circular mean must be near 00:00 (not 12:00!)
        repo.logManualSession(day, 15, 45, 23, 45, WakeMode.NATURAL_NO_ALARM, false, ZoneOffset.UTC)
        repo.logManualSession(day + 1, 16, 15, 0, 15, WakeMode.NATURAL_NO_ALARM, false, ZoneOffset.UTC)

        val profile = repo.getProfile()
        val distFromMidnight = minOf(profile.typicalWakeMinutesOfDay, 1440 - profile.typicalWakeMinutesOfDay)
        assertTrue("Expected circular mean near midnight (0), was ${profile.typicalWakeMinutesOfDay}", distFromMidnight <= 5)

        // Explicit 22:30 typical wake must produce non-negative typicalWakeMinutesOfDay in SleepDebtAnalysis
        val lateProfile = profile.copy(typicalWakeMinutesOfDay = 22 * 60 + 30)
        val analysis = debtEngine.analyzeSleepDebtForDay(day + 1, lateProfile, emptyMap())
        assertEquals(22 * 60 + 30, analysis.typicalWakeMinutesOfDay)
        assertTrue(analysis.circadianForecast.morningPeakStartMin in 0..1439)
    }

    @Test
    fun `daytime sleeper session assigns referenceDateEpochDay to wake-up local date`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, debtEngine)
        val day = LocalDate.of(2026, 12, 5).toEpochDay()

        val sid = repo.logManualSession(
            epochDay = day,
            bedHour = 6,
            bedMinute = 0,
            wakeHour = 14,
            wakeMinute = 0,
            wakeMode = WakeMode.NATURAL_NO_ALARM,
            generateDemoStages = false,
            zoneId = ZoneOffset.UTC
        )!!
        val session = repo.getSessionById(sid)!!
        assertEquals(day, session.referenceDateEpochDay)
        assertEquals(8 * 60 * 60_000L, session.sleepDurationMs)
    }

    @Test
    fun `social jetlag uses custom restDaysBitmask instead of hardcoded Saturday and Sunday`() {
        val monday = LocalDate.of(2026, 12, 7) // Monday
        assertEquals(DayOfWeek.MONDAY, monday.dayOfWeek)
        val monEpoch = monday.toEpochDay()
        // Custom rest days: Mon (bit 0) and Tue (bit 1)
        val monTueMask = (1 shl 0) or (1 shl 1)

        val sessions = (0 until 7).map { offset ->
            val day = monEpoch + offset
            val date = LocalDate.ofEpochDay(day)
            val isMonTue = date.dayOfWeek == DayOfWeek.MONDAY || date.dayOfWeek == DayOfWeek.TUESDAY
            val bedHour = if (isMonTue) 4 else 1
            val bedMs = date.atTime(bedHour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            SleepSessionEntity(
                id = (offset + 1).toLong(),
                referenceDateEpochDay = day,
                sessionType = SessionType.NIGHT,
                trackingMode = TrackingMode.PASSIVE,
                startTimeMs = bedMs,
                endTimeMs = bedMs + 420 * 60_000L,
                asleepTimeMs = bedMs,
                wakeUpTimeMs = bedMs + 420 * 60_000L,
                zoneOffsetSeconds = 0,
                sleepDurationMs = 420 * 60_000L
            )
        }

        val reportCustom = insightsEngine.buildReport(
            sessions = sessions,
            startEpochDay = monEpoch,
            endEpochDay = monEpoch + 6,
            rangeLabel = "7d",
            targetSleepMinutes = 480,
            latestEstimatedDebtMinutes = 0,
            restDaysBitmask = monTueMask
        )
        // Mon/Tue midpoint differs by 180 minutes from Wed-Sun midpoint
        assertEquals(180, reportCustom.regularity.socialJetlagMinutes)
    }

    @Test
    fun `chronotype quiz and 14-day inference classify night owls accurately`() {
        assertEquals(Chronotype.EARLY, insightsEngine.scoreChronotypeQuiz(listOf(0, 0, 1, 0, 1)))
        assertEquals(Chronotype.NIGHT_OWL, insightsEngine.scoreChronotypeQuiz(listOf(3, 3, 3, 2, 3)))

        val baseDay = 20_600L
        val nightOwlSessions = (0 until 5).map { idx ->
            val d = baseDay + idx
            val bedMs = LocalDate.ofEpochDay(d).atTime(3, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
            SleepSessionEntity(
                id = (idx + 1).toLong(),
                referenceDateEpochDay = d,
                sessionType = SessionType.NIGHT,
                trackingMode = TrackingMode.PASSIVE,
                startTimeMs = bedMs,
                endTimeMs = bedMs + 450 * 60_000L,
                asleepTimeMs = bedMs,
                wakeUpTimeMs = bedMs + 450 * 60_000L,
                zoneOffsetSeconds = 0,
                sleepDurationMs = 450 * 60_000L
            )
        }
        val assessment = insightsEngine.inferChronotypeFromSessions(nightOwlSessions, UserPreferencesState.DEFAULT_REST_DAYS_BITMASK)
        assertNotNull(assessment)
        assertEquals(Chronotype.NIGHT_OWL, assessment!!.chronotype)
    }

    @Test
    fun `work night mode, anchor sleep, caffeine cutoff, strategic nap, and capped repayment plan compute correctly`() {
        val manager = SleepScheduleManager(
            alarmClock = NoOpAlarmClockPort(),
            alarmStore = SimpleAlarmStore(),
            sleepRecordRepository = SleepRecordRepository(InMemorySleepRecordStore(), debtEngine),
            preferencesSource = SimplePrefsSource(),
            sleepDebtEngine = debtEngine,
            nowProvider = { ZonedDateTime.of(2026, 12, 9, 20, 0, 0, 0, ZoneOffset.UTC) }
        )

        val prefs = UserPreferencesState(
            workNightEnabled = true,
            workNightEndHour = 2,
            workNightEndMinute = 0,
            anchorSleepEnabled = true,
            anchorStartHour = 3,
            anchorStartMinute = 0,
            caffeineCutoffHoursBeforeBed = 8
        )
        val rec = manager.computeRecommendation(
            prefs = prefs,
            personalSleepNeedMinutes = 480,
            recentSessions = emptyList(),
            estimatedDebtMinutes = 420,
            today = LocalDate.of(2026, 12, 9),
            debtStatusLevel = DebtStatusLevel.HIGH,
            typicalWakeMinutesOfDay = 10 * 60
        )

        assertTrue(rec.isWorkNightApplied)
        assertEquals(2 * 60 + 15, rec.recommendedBedtimeMinutesOfDay)
        // Caffeine cutoff 8h before 02:15 -> 18:15
        assertEquals(18 * 60 + 15, rec.caffeineCutoffMinutesOfDay)
        assertNotNull(rec.anchorWindow)
        assertTrue(rec.anchorWindow!!.isOverlappingPlannedSleep)
        assertNotNull(rec.strategicNap)
        assertEquals(90, rec.strategicNap!!.recommendedDurationMin)
        assertTrue(rec.repaymentPlanDays.isNotEmpty())
        assertTrue(rec.repaymentPlanDays.all { it.extraSleepMinutes <= 90 })
    }

    @Test
    fun `missing days lower debt confidence, high debt triggers safety caution, and energy score blends phase`() {
        val today = 20_700L
        val profile = UserSleepProfileEntity(
            targetSleepNeedMinutes = 480,
            autoCalibrateEnabled = false,
            typicalWakeMinutesOfDay = 420 // 07:00
        )
        // Only 3 tracked days out of 14, each 5h -> 3 * 180m weighted debt >= 300m
        val aggs = mapOf(
            today to DailySleepAggregate(today, true, 300, 0, 1.0f),
            (today - 1) to DailySleepAggregate(today - 1, true, 300, 0, 1.0f),
            (today - 2) to DailySleepAggregate(today - 2, true, 300, 0, 1.0f)
        )
        val analysis = debtEngine.analyzeSleepDebtForDay(today, profile, aggs)
        assertEquals(3, analysis.trackedDaysInWindow)
        assertEquals(11, analysis.missingDaysInWindow)
        assertTrue(analysis.isLowConfidence)
        assertTrue(analysis.isHighDebtSafetyCaution)

        val morningPeakEnergy = debtEngine.computeTodayEnergyScore(analysis, 9 * 60 + 30, latestMorningEnergyScore = 4)
        val dipEnergy = debtEngine.computeTodayEnergyScore(analysis, 14 * 60 + 30, latestMorningEnergyScore = 4)
        assertEquals(CircadianPhase.MORNING_PEAK, morningPeakEnergy.circadianPhase)
        assertEquals(CircadianPhase.AFTERNOON_DIP, dipEnergy.circadianPhase)
        assertTrue(morningPeakEnergy.score > dipEnergy.score)

        val insights = insightsEngine.buildPeriodInsights(
            sessions90 = emptyList(),
            moods7d = emptyList(),
            soundEventsBySession7d = emptyMap(),
            reportStartEpochDay = today - 6,
            reportEndEpochDay = today,
            reportRangeLabel = "7d",
            todayEpochDay = today,
            targetSleepMinutes = 480,
            latestEstimatedDebtMinutes = analysis.cumulativeDebtMinutes,
            dismissedEpochByType = emptyMap()
        )
        assertTrue(insights.warnings.any { it.type == SleepWarningType.HIGH_DEBT_SAFETY })
    }

    @Test
    fun `computeNoteImpacts calculates baseline delta and average energy per sleep note`() {
        val s1 = SleepSessionEntity(
            id = 1L, referenceDateEpochDay = 20_000L, sessionType = SessionType.NIGHT,
            trackingMode = TrackingMode.PASSIVE, startTimeMs = 0L, endTimeMs = 360 * 60_000L,
            asleepTimeMs = 0L, wakeUpTimeMs = 360 * 60_000L, zoneOffsetSeconds = 0,
            sleepDurationMs = 360 * 60_000L, sleepRating = 2
        )
        val s2 = SleepSessionEntity(
            id = 2L, referenceDateEpochDay = 20_001L, sessionType = SessionType.NIGHT,
            trackingMode = TrackingMode.PASSIVE, startTimeMs = 0L, endTimeMs = 480 * 60_000L,
            asleepTimeMs = 0L, wakeUpTimeMs = 480 * 60_000L, zoneOffsetSeconds = 0,
            sleepDurationMs = 480 * 60_000L, sleepRating = 5
        )
        val coffee = SleepNoteEntity(id = 10L, name = "Late Coffee", iconKey = "coffee", impactType = NoteImpactType.NEGATIVE)
        val impacts = insightsEngine.computeNoteImpacts(
            sessions = listOf(s1, s2),
            notes = listOf(coffee),
            crossRefs = listOf(SessionNoteCrossRef(1L, 10L)),
            moods = listOf(MoodEntryEntity(sessionId = 1L, dateEpochDay = 20_000L, morningEnergyScore = 2, moodLabel = "Tired", createdAtMs = 1L))
        )
        assertEquals(1, impacts.size)
        assertEquals(360, impacts.single().avgSleepMinutes)
        assertEquals(-60, impacts.single().deltaSleepMinutesVsBaseline)
        assertEquals(2.0f, impacts.single().avgEnergyScore)
    }
}
