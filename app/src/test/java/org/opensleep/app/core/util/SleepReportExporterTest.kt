package org.opensleep.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.domain.engine.SleepInsightsEngine
import java.time.LocalDate
import java.time.ZoneOffset

class SleepReportExporterTest {

    private val insightsEngine = SleepInsightsEngine()
    private val exporter = SleepReportExporter.createForTest(insightsEngine)

    @Test
    fun `CSV output includes tracked nights and no-data placeholders while PDF row list preserves all nights beyond 18 rows`() {
        val endDay = 20_600L
        val startDay = endDay - 24L // 25-day range (> 18 legacy cap)
        val sessions = (0..24).map { idx ->
            val d = startDay + idx
            val bedMs = LocalDate.ofEpochDay(d).atTime(2, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
            SleepSessionEntity(
                id = (idx + 1).toLong(),
                referenceDateEpochDay = d,
                sessionType = SessionType.NIGHT,
                trackingMode = TrackingMode.PASSIVE,
                wakeMode = WakeMode.SMART_ALARM,
                startTimeMs = bedMs,
                endTimeMs = bedMs + 420 * 60_000L,
                asleepTimeMs = bedMs + 15 * 60_000L,
                wakeUpTimeMs = bedMs + 420 * 60_000L,
                zoneOffsetSeconds = 0,
                sleepDurationMs = 405 * 60_000L,
                isIncomplete = false,
                isDemo = false
            )
        }
        val report = insightsEngine.buildReport(
            sessions = sessions,
            startEpochDay = startDay,
            endEpochDay = endDay,
            rangeLabel = "25d",
            targetSleepMinutes = 480,
            latestEstimatedDebtMinutes = 120
        )

        val (csv, rowCount) = exporter.buildCsvContent(report, sessions.drop(1)) // omit 1st day to test No_Data row
        assertEquals(24, rowCount)
        assertTrue(csv.contains("No_Data"))
        assertTrue(csv.contains("SMART_ALARM"))

        val pdfLines = exporter.buildNightRowLines(report, sessions)
        assertEquals(25, pdfLines.size)
    }
}
