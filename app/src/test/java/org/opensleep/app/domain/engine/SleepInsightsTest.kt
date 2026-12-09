package org.opensleep.app.domain.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.SoundCategory
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.domain.model.DataProvenance
import org.opensleep.app.domain.model.SleepWarningType
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

class SleepInsightsTest {

    private val engine = SleepInsightsEngine()

    @Test
    fun `manual entry keeps SOL and efficiency null while demo flag comes from session`() {
        val baseDay = 20_000L
        val manualDemoSession = SleepSessionEntity(
            id = 10L,
            referenceDateEpochDay = baseDay,
            sessionType = SessionType.NIGHT,
            trackingMode = TrackingMode.MANUAL,
            wakeMode = WakeMode.NATURAL_NO_ALARM,
            startTimeMs = 1_000_000L,
            endTimeMs = 1_000_000L + 450 * 60_000L,
            asleepTimeMs = 1_000_000L,
            wakeUpTimeMs = 1_000_000L + 450 * 60_000L,
            zoneOffsetSeconds = ZoneOffset.UTC.totalSeconds,
            sleepDurationMs = 450 * 60_000L,
            isDemo = true
        )
        val metrics = engine.computeNightMetrics(manualDemoSession)
        assertNull(metrics.solMinutes)
        assertNull(metrics.sleepEfficiencyPct)
        assertEquals(DataProvenance.MANUAL, metrics.provenance)
        assertTrue(metrics.isDemoData)

        val report = engine.buildReport(
            sessions = listOf(manualDemoSession),
            startEpochDay = baseDay - 6,
            endEpochDay = baseDay,
            rangeLabel = "7d",
            targetSleepMinutes = 480,
            latestEstimatedDebtMinutes = 0
        )
        assertEquals(0, report.validNightsCount)
        assertEquals(1, report.excludedDemoCount)
        assertFalse(report.regularity.hasSufficientData)
    }

    @Test
    fun `circular regularity handles midnight crossing 23_50 to 00_10`() {
        val times = listOf(23 * 60 + 50, 10, 23 * 60 + 55, 5, 23 * 60 + 58)
        val (med, mad) = engine.circularMedianAndMad(times)
        val diffFromMidnight = abs(engine.circularDiffMinutes(med, 0))
        assertTrue("Median must be near midnight, was $med", diffFromMidnight <= 10)
        assertTrue("MAD must be small across midnight, was $mad", mad <= 10)
    }

    @Test
    fun `period insights evaluates all 5 warnings and respects 3-day dismissal suppression`() {
        val today = 20_500L
        // 5 valid nights (1..5 days ago): short sleep (360m vs 480m target), irregular bedtimes,
        // high WASO (45m), low rating (2), and >=5 snoring events per night -> triggers all 5 warnings
        val bedHours = listOf(21, 1, 22, 2, 23)
        val sessions = (0 until 5).map { idx ->
            val day = today - idx
            val bedH = bedHours[idx]
            val bedMs = LocalDate.ofEpochDay(day).atTime(bedH, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            SleepSessionEntity(
                id = (idx + 1).toLong(),
                referenceDateEpochDay = day,
                sessionType = SessionType.NIGHT,
                trackingMode = TrackingMode.PASSIVE,
                wakeMode = WakeMode.HARD_ALARM,
                startTimeMs = bedMs,
                endTimeMs = bedMs + 420 * 60_000L,
                asleepTimeMs = bedMs + 15 * 60_000L,
                wakeUpTimeMs = bedMs + 375 * 60_000L,
                zoneOffsetSeconds = 0,
                awakeDurationMs = 45 * 60_000L,
                sleepDurationMs = 360 * 60_000L,
                sleepRating = 2,
                isIncomplete = false,
                isDemo = false
            )
        }
        val moods = sessions.map { s ->
            MoodEntryEntity(
                sessionId = s.id,
                dateEpochDay = s.referenceDateEpochDay,
                morningEnergyScore = 2,
                moodLabel = "Mệt",
                createdAtMs = s.endTimeMs
            )
        }
        val sounds = sessions.associate { s ->
            s.id to (1..5).map { k ->
                SoundEventEntity(
                    sessionId = s.id,
                    offsetSeconds = k * 60,
                    durationSeconds = 3,
                    category = SoundCategory.SNORING,
                    confidence = 0.8f,
                    decibelPeak = -30f
                )
            }
        }

        val allInsights = engine.buildPeriodInsights(
            sessions90 = sessions,
            moods7d = moods,
            soundEventsBySession7d = sounds,
            reportStartEpochDay = today - 6,
            reportEndEpochDay = today,
            reportRangeLabel = "7d",
            todayEpochDay = today,
            targetSleepMinutes = 480,
            latestEstimatedDebtMinutes = 300,
            dismissedEpochByType = emptyMap()
        )

        assertEquals(5, allInsights.activeReport.validNightsCount)
        assertEquals(
            setOf(
                SleepWarningType.SHORT_DURATION,
                SleepWarningType.IRREGULAR_SCHEDULE,
                SleepWarningType.FRAGMENTED_SLEEP,
                SleepWarningType.LOW_RESTORATION,
                SleepWarningType.NOCTURNAL_SOUND_SIGNAL
            ),
            allInsights.warnings.map { it.type }.toSet()
        )

        // Dismiss SHORT_DURATION 1 day ago (suppressed) and FRAGMENTED_SLEEP 3 days ago (re-appears)
        val suppressedInsights = engine.buildPeriodInsights(
            sessions90 = sessions,
            moods7d = moods,
            soundEventsBySession7d = sounds,
            reportStartEpochDay = today - 6,
            reportEndEpochDay = today,
            reportRangeLabel = "7d",
            todayEpochDay = today,
            targetSleepMinutes = 480,
            latestEstimatedDebtMinutes = 300,
            dismissedEpochByType = mapOf(
                SleepWarningType.SHORT_DURATION.name to today - 1L,
                SleepWarningType.FRAGMENTED_SLEEP.name to today - 3L
            )
        )
        val types = suppressedInsights.warnings.map { it.type }.toSet()
        assertFalse(SleepWarningType.SHORT_DURATION in types)
        assertTrue(SleepWarningType.FRAGMENTED_SLEEP in types)
    }
}
