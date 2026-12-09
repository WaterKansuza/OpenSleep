package org.opensleep.app.domain.engine

import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.SoundCategory
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SessionNoteCrossRef
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.model.Chronotype
import org.opensleep.app.domain.model.ChronotypeAssessment
import org.opensleep.app.domain.model.ChronotypeSource
import org.opensleep.app.domain.model.DataProvenance
import org.opensleep.app.domain.model.PeriodSleepInsights
import org.opensleep.app.domain.model.RegularityNightPoint
import org.opensleep.app.domain.model.SleepHealthReport
import org.opensleep.app.domain.model.SleepHealthWarning
import org.opensleep.app.domain.model.SleepNoteImpact
import org.opensleep.app.domain.model.SleepQualityMetrics
import org.opensleep.app.domain.model.SleepRegularitySummary
import org.opensleep.app.domain.model.SleepWarningType
import org.opensleep.app.domain.model.WarningSeverity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Deep in-process SleepInsights module: single-pass normalization and calculation
 * of nightly quality metrics, circadian regularity, period reports, and non-diagnostic warnings.
 */
@Singleton
class SleepInsightsEngine @Inject constructor() {

    fun computeNightMetrics(
        session: SleepSessionEntity,
        epochs: List<SleepEpochEntity> = emptyList()
    ): SleepQualityMetrics {
        val tstMin = max(0, (session.sleepDurationMs / 60_000L).toInt())

        if (session.trackingMode == TrackingMode.MANUAL) {
            return SleepQualityMetrics(
                tstMinutes = tstMin,
                tibMinutes = tstMin,
                solMinutes = null,
                wasoMinutes = null,
                sleepEfficiencyPct = null,
                awakeningsCount = session.microAwakeningsCount,
                coveragePct = 100,
                provenance = DataProvenance.MANUAL,
                isDemoData = session.isDemo
            )
        }

        val rawTibMin = ((session.endTimeMs - session.startTimeMs) / 60_000L).toInt()
        val tibMin = max(tstMin, rawTibMin)
        val solMin = if (session.asleepTimeMs >= session.startTimeMs) {
            ((session.asleepTimeMs - session.startTimeMs) / 60_000L).toInt()
        } else {
            null
        }
        val wasoMin = max(0, (session.awakeDurationMs / 60_000L).toInt())
        val efficiencyPct = if (tibMin > 0) {
            min(100, ((tstMin.toFloat() / tibMin.toFloat()) * 100f).roundToInt())
        } else {
            null
        }
        val expectedEpochs = max(1, tibMin * 2)
        val coverage = if (epochs.isNotEmpty()) {
            min(100, ((epochs.size.toFloat() / expectedEpochs.toFloat()) * 100f).roundToInt())
        } else {
            85
        }
        val provenance = when (session.trackingMode) {
            TrackingMode.SONAR -> DataProvenance.MEASURED_SONAR
            TrackingMode.PASSIVE -> DataProvenance.MEASURED_PASSIVE
            TrackingMode.MANUAL -> DataProvenance.MANUAL
        }

        return SleepQualityMetrics(
            tstMinutes = tstMin,
            tibMinutes = tibMin,
            solMinutes = solMin,
            wasoMinutes = wasoMin,
            sleepEfficiencyPct = efficiencyPct,
            awakeningsCount = session.microAwakeningsCount,
            coveragePct = coverage,
            provenance = provenance,
            isDemoData = session.isDemo
        )
    }

    fun buildReport(
        sessions: List<SleepSessionEntity>,
        startEpochDay: Long,
        endEpochDay: Long,
        rangeLabel: String,
        targetSleepMinutes: Int,
        latestEstimatedDebtMinutes: Int,
        restDaysBitmask: Int = UserPreferencesState.DEFAULT_REST_DAYS_BITMASK
    ): SleepHealthReport {
        val inRange = sessions.filter {
            !it.isIncomplete && it.referenceDateEpochDay in startEpochDay..endEpochDay
        }
        val excludedDemoCount = inRange.count { it.isDemo }
        val realSessions = inRange.filter { !it.isDemo }

        val nightSessions = realSessions.filter {
            it.sessionType == SessionType.NIGHT && it.sleepDurationMs > 0L
        }
        val napSessions = realSessions.filter {
            it.sessionType == SessionType.NAP && it.sleepDurationMs > 0L
        }

        val regularity = analyzeRegularity(
            realNightSessions = nightSessions,
            startEpochDay = startEpochDay,
            endEpochDay = endEpochDay,
            restDaysBitmask = restDaysBitmask
        )

        val totalDays = (endEpochDay - startEpochDay + 1).toInt().coerceAtLeast(1)
        val validNightsCount = regularity.validNightsCount
        val coveragePct = ((validNightsCount.toFloat() / totalDays.toFloat()) * 100f)
            .roundToInt()
            .coerceIn(0, 100)

        val durations = nightSessions.map { (it.sleepDurationMs / 60_000L).toInt() }
        val avgSleep = if (durations.isNotEmpty()) durations.average().roundToInt() else 0
        val medSleep = linearMedian(durations)

        val metricsList = nightSessions.map { computeNightMetrics(it) }
        val effs = metricsList.mapNotNull { it.sleepEfficiencyPct }
        val sols = metricsList.mapNotNull { it.solMinutes }
        val wasos = metricsList.mapNotNull { it.wasoMinutes }

        val avgEff = if (effs.isNotEmpty()) effs.average().roundToInt() else null
        val avgSol = if (sols.isNotEmpty()) sols.average().roundToInt() else null
        val avgWaso = if (wasos.isNotEmpty()) wasos.average().roundToInt() else null

        val napCount = napSessions.size
        val avgNapMin = if (napCount > 0) {
            napSessions.map { (it.sleepDurationMs / 60_000L).toInt() }.average().roundToInt()
        } else {
            0
        }

        val passiveCount = nightSessions.count { it.trackingMode == TrackingMode.PASSIVE }
        val sonarCount = nightSessions.count { it.trackingMode == TrackingMode.SONAR }
        val manualCount = nightSessions.count { it.trackingMode == TrackingMode.MANUAL }
        val sourceLabel = if (nightSessions.isEmpty()) {
            "Chưa có dữ liệu"
        } else {
            "Passive ($passiveCount) · Sonar ($sonarCount) · Manual ($manualCount)"
        }

        val observations = buildList {
            if (validNightsCount < min(5, totalDays)) {
                add("Mới có $validNightsCount/$totalDays đêm dữ liệu thật — chưa đủ mẫu để khẳng định xu hướng.")
            } else {
                if (avgSleep < targetSleepMinutes - 35) {
                    add("Ngủ trung bình ${fmtHm(avgSleep)}, thấp hơn mục tiêu ${fmtHm(targetSleepMinutes)}.")
                } else {
                    add("Ngủ trung bình ${fmtHm(avgSleep)}, bám sát mục tiêu cá nhân.")
                }
                if (regularity.hasSufficientData) {
                    if (regularity.bedtimeVariabilityMin <= 30) {
                        add("Giờ đi ngủ ổn định (±${regularity.bedtimeVariabilityMin}p quanh ${regularity.typicalBedtimeLabel}).")
                    } else {
                        add("Giờ đi ngủ dao động ±${regularity.bedtimeVariabilityMin}p giữa các ngày.")
                    }
                }
            }
        }

        return SleepHealthReport(
            rangeLabel = rangeLabel,
            startEpochDay = startEpochDay,
            endEpochDay = endEpochDay,
            totalDays = totalDays,
            validNightsCount = validNightsCount,
            coveragePct = coveragePct,
            avgSleepMinutes = avgSleep,
            medianSleepMinutes = medSleep,
            avgEfficiencyPct = avgEff,
            avgSolMinutes = avgSol,
            avgWasoMinutes = avgWaso,
            napCount = napCount,
            avgNapMinutes = avgNapMin,
            dominantSourceLabel = sourceLabel,
            latestEstimatedDebtMinutes = latestEstimatedDebtMinutes,
            regularity = regularity,
            observations = observations,
            excludedDemoCount = excludedDemoCount
        )
    }

    fun buildPeriodInsights(
        sessions90: List<SleepSessionEntity>,
        moods7d: List<MoodEntryEntity>,
        soundEventsBySession7d: Map<Long, List<SoundEventEntity>>,
        reportStartEpochDay: Long,
        reportEndEpochDay: Long,
        reportRangeLabel: String,
        todayEpochDay: Long,
        targetSleepMinutes: Int,
        latestEstimatedDebtMinutes: Int,
        dismissedEpochByType: Map<String, Long>,
        restDaysBitmask: Int = UserPreferencesState.DEFAULT_REST_DAYS_BITMASK
    ): PeriodSleepInsights {
        val activeReport = buildReport(
            sessions = sessions90,
            startEpochDay = reportStartEpochDay,
            endEpochDay = reportEndEpochDay,
            rangeLabel = reportRangeLabel,
            targetSleepMinutes = targetSleepMinutes,
            latestEstimatedDebtMinutes = latestEstimatedDebtMinutes,
            restDaysBitmask = restDaysBitmask
        )

        val report7d = if (reportStartEpochDay == todayEpochDay - 6 && reportEndEpochDay == todayEpochDay) {
            activeReport
        } else {
            buildReport(
                sessions = sessions90,
                startEpochDay = todayEpochDay - 6,
                endEpochDay = todayEpochDay,
                rangeLabel = "7 ngày gần nhất",
                targetSleepMinutes = targetSleepMinutes,
                latestEstimatedDebtMinutes = latestEstimatedDebtMinutes,
                restDaysBitmask = restDaysBitmask
            )
        }

        val sessions7d = sessions90.filter {
            it.referenceDateEpochDay in (todayEpochDay - 6)..todayEpochDay
        }
        val warnings = evaluateWarnings(
            report7d = report7d,
            recentSessions7d = sessions7d,
            recentMoods7d = moods7d,
            soundEventsBySession = soundEventsBySession7d,
            targetSleepMinutes = targetSleepMinutes,
            latestEstimatedDebtMinutes = latestEstimatedDebtMinutes,
            dismissedEpochByType = dismissedEpochByType,
            todayEpochDay = todayEpochDay
        )

        return PeriodSleepInsights(
            activeReport = activeReport,
            warnings = warnings
        )
    }

    fun scoreChronotypeQuiz(answers: List<Int>): Chronotype {
        val total = answers.sumOf { it.coerceIn(0, 3) }
        return when {
            total <= 3 -> Chronotype.EARLY
            total <= 7 -> Chronotype.INTERMEDIATE
            total <= 11 -> Chronotype.LATE
            else -> Chronotype.NIGHT_OWL
        }
    }

    fun inferChronotypeFromSessions(
        sessions14d: List<SleepSessionEntity>,
        restDaysBitmask: Int = UserPreferencesState.DEFAULT_REST_DAYS_BITMASK,
        personalSleepNeedMinutes: Int = 480
    ): ChronotypeAssessment? {
        val validNights = sessions14d.filter {
            !it.isIncomplete &&
                !it.isDemo &&
                it.sessionType == SessionType.NIGHT &&
                it.sleepDurationMs > 0L
        }
        if (validNights.size < 3) return null

        val restDayNights = validNights.filter { s ->
            val dow = LocalDate.ofEpochDay(s.referenceDateEpochDay).dayOfWeek
            isRestDay(dow, restDaysBitmask)
        }
        val sample = if (restDayNights.size >= 2) restDayNights else validNights
        val midpoints = sample.map { s ->
            val offset = ZoneOffset.ofTotalSeconds(s.zoneOffsetSeconds)
            val bedLocal = Instant.ofEpochMilli(s.asleepTimeMs).atOffset(offset).toLocalTime()
            val wakeLocal = Instant.ofEpochMilli(s.wakeUpTimeMs).atOffset(offset).toLocalTime()
            val bedMin = bedLocal.hour * 60 + bedLocal.minute
            val wakeMin = wakeLocal.hour * 60 + wakeLocal.minute
            val dur = wrapMinutes(wakeMin - bedMin)
            wrapMinutes(bedMin + dur / 2)
        }
        val (medMidpoint, _) = circularMedianAndMad(midpoints)
        val chronotype = when {
            medMidpoint < 150 -> Chronotype.EARLY                 // < 02:30
            medMidpoint < 255 -> Chronotype.INTERMEDIATE          // 02:30 - 04:15
            medMidpoint < 360 -> Chronotype.LATE                  // 04:15 - 06:00
            medMidpoint <= 960 -> Chronotype.NIGHT_OWL            // 06:00 - 16:00 (night/day sleeper)
            else -> Chronotype.EARLY
        }
        val idealBed = wrapMinutes(medMidpoint - personalSleepNeedMinutes / 2)
        val idealWake = wrapMinutes(idealBed + personalSleepNeedMinutes)
        return ChronotypeAssessment(
            chronotype = chronotype,
            source = ChronotypeSource.AUTO_14D,
            midpointMinutesOfDay = medMidpoint,
            idealBedtimeMin = idealBed,
            idealWakeMin = idealWake,
            sampleNights = sample.size
        )
    }

    fun resolveChronotypeAssessment(
        prefs: UserPreferencesState,
        sessions14d: List<SleepSessionEntity>,
        personalSleepNeedMinutes: Int
    ): ChronotypeAssessment {
        val inferred = inferChronotypeFromSessions(sessions14d, prefs.restDaysBitmask, personalSleepNeedMinutes)
        if (prefs.chronotypeMode == "AUTO") {
            if (inferred != null) return inferred
            val wake = prefs.weekdayWakeHour * 60 + prefs.weekdayWakeMinute
            val bed = wrapMinutes(wake - personalSleepNeedMinutes)
            val mid = wrapMinutes(bed + personalSleepNeedMinutes / 2)
            return ChronotypeAssessment(
                chronotype = Chronotype.INTERMEDIATE,
                source = ChronotypeSource.AUTO_14D,
                midpointMinutesOfDay = mid,
                idealBedtimeMin = bed,
                idealWakeMin = wake,
                sampleNights = 0
            )
        }
        val explicit = runCatching { Chronotype.valueOf(prefs.chronotypeMode) }
            .getOrDefault(Chronotype.INTERMEDIATE)
        val defaultMid = when (explicit) {
            Chronotype.EARLY -> 120        // 02:00
            Chronotype.INTERMEDIATE -> 210 // 03:30
            Chronotype.LATE -> 300         // 05:00
            Chronotype.NIGHT_OWL -> 420    // 07:00
        }
        val idealBed = wrapMinutes(defaultMid - personalSleepNeedMinutes / 2)
        val idealWake = wrapMinutes(idealBed + personalSleepNeedMinutes)
        return ChronotypeAssessment(
            chronotype = explicit,
            source = if (prefs.chronotypeQuizScore != null) ChronotypeSource.QUIZ else ChronotypeSource.MANUAL,
            midpointMinutesOfDay = defaultMid,
            idealBedtimeMin = idealBed,
            idealWakeMin = idealWake,
            sampleNights = inferred?.sampleNights ?: 0
        )
    }

    fun computeNoteImpacts(
        sessions: List<SleepSessionEntity>,
        notes: List<SleepNoteEntity>,
        crossRefs: List<SessionNoteCrossRef>,
        moods: List<MoodEntryEntity>
    ): List<SleepNoteImpact> {
        val realNights = sessions.filter {
            !it.isIncomplete && !it.isDemo && it.sessionType == SessionType.NIGHT && it.sleepDurationMs > 0L
        }
        if (realNights.isEmpty()) return emptyList()

        val baselineAvgSleepMin = realNights.map { (it.sleepDurationMs / 60_000L).toInt() }.average().roundToInt()
        val sessionById = realNights.associateBy { it.id }
        val moodBySessionId = moods.mapNotNull { m -> m.sessionId?.let { it to m.morningEnergyScore } }.toMap()
        val sessionIdsByNote = crossRefs.groupBy({ it.noteId }, { it.sessionId })

        return notes.mapNotNull { note ->
            val linkedSessions = sessionIdsByNote[note.id]
                .orEmpty()
                .distinct()
                .mapNotNull { sessionById[it] }
            if (linkedSessions.isEmpty()) return@mapNotNull null

            val avgSleep = linkedSessions.map { (it.sleepDurationMs / 60_000L).toInt() }.average().roundToInt()
            val effs = linkedSessions.mapNotNull { computeNightMetrics(it).sleepEfficiencyPct }
            val avgEff = if (effs.isNotEmpty()) effs.average().roundToInt() else null
            val energies = linkedSessions.mapNotNull { s ->
                moodBySessionId[s.id] ?: s.sleepRating
            }
            val avgEnergy = if (energies.isNotEmpty()) energies.average().toFloat() else null

            SleepNoteImpact(
                noteId = note.id,
                noteName = note.name,
                impactType = note.impactType,
                sessionCount = linkedSessions.size,
                avgSleepMinutes = avgSleep,
                avgEfficiencyPct = avgEff,
                avgEnergyScore = avgEnergy,
                deltaSleepMinutesVsBaseline = avgSleep - baselineAvgSleepMin
            )
        }.sortedByDescending { it.sessionCount }
    }

    internal fun circularMedianAndMad(minutesList: List<Int>): Pair<Int, Int> {
        if (minutesList.isEmpty()) return 0 to 0
        val anchor = circularMeanMinutes(minutesList)
        val offsets = minutesList.map { circularDiffMinutes(it, anchor) }.sorted()
        val medOffset = linearMedian(offsets)
        val median = wrapMinutes(anchor + medOffset)
        val absDevs = minutesList.map { abs(circularDiffMinutes(it, median)) }.sorted()
        val mad = linearMedian(absDevs)
        return median to mad
    }

    internal fun circularDiffMinutes(a: Int, b: Int): Int {
        var diff = a - b
        while (diff > 720) diff -= MINUTES_IN_DAY
        while (diff < -720) diff += MINUTES_IN_DAY
        return diff
    }

    private fun analyzeRegularity(
        realNightSessions: List<SleepSessionEntity>,
        startEpochDay: Long,
        endEpochDay: Long,
        restDaysBitmask: Int = UserPreferencesState.DEFAULT_REST_DAYS_BITMASK
    ): SleepRegularitySummary {
        val totalDays = (endEpochDay - startEpochDay + 1).toInt().coerceAtLeast(1)
        val requiredNights = if (totalDays <= 7) 5 else min(10, ceil(totalDays * 0.6).toInt())

        val validMainByDay = realNightSessions
            .asSequence()
            .filter {
                !it.isIncomplete &&
                    !it.isDemo &&
                    it.sessionType == SessionType.NIGHT &&
                    it.sleepDurationMs > 0L &&
                    it.referenceDateEpochDay in startEpochDay..endEpochDay
            }
            .groupBy { it.referenceDateEpochDay }
            .mapValues { (_, list) -> list.maxByOrNull { it.sleepDurationMs }!! }

        val dateFmt = DateTimeFormatter.ofPattern("dd/MM")
        val points = validMainByDay.keys.sorted().map { day ->
            val s = validMainByDay[day]!!
            val offset = ZoneOffset.ofTotalSeconds(s.zoneOffsetSeconds)
            val bedLocal = Instant.ofEpochMilli(s.asleepTimeMs).atOffset(offset).toLocalTime()
            val wakeLocal = Instant.ofEpochMilli(s.wakeUpTimeMs).atOffset(offset).toLocalTime()
            val bedMin = bedLocal.hour * 60 + bedLocal.minute
            val wakeMin = wakeLocal.hour * 60 + wakeLocal.minute
            val date = LocalDate.ofEpochDay(day)
            val isRest = isRestDay(date.dayOfWeek, restDaysBitmask)
            RegularityNightPoint(
                epochDay = day,
                dayLabel = date.format(dateFmt),
                bedtimeMinutes = bedMin,
                wakeMinutes = wakeMin,
                durationMinutes = (s.sleepDurationMs / 60_000L).toInt(),
                isWeekend = isRest
            )
        }

        val coverage = ((points.size.toFloat() / totalDays.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        if (points.isEmpty()) {
            return SleepRegularitySummary(
                windowDays = totalDays,
                validNightsCount = 0,
                requiredNights = requiredNights,
                hasSufficientData = false,
                coveragePct = 0,
                typicalBedtimeLabel = "--:--",
                typicalWakeLabel = "--:--",
                sleepMidpointLabel = "--:--",
                bedtimeVariabilityMin = 0,
                wakeVariabilityMin = 0,
                durationVariabilityMin = 0,
                weekendShiftMin = null,
                nightlyPoints = emptyList()
            )
        }

        val (bedMed, bedMad) = circularMedianAndMad(points.map { it.bedtimeMinutes })
        val (wakeMed, wakeMad) = circularMedianAndMad(points.map { it.wakeMinutes })
        val midpoints = points.map { p ->
            val dur = wrapMinutes(p.wakeMinutes - p.bedtimeMinutes)
            wrapMinutes(p.bedtimeMinutes + dur / 2)
        }
        val (midMed, _) = circularMedianAndMad(midpoints)

        val durations = points.map { it.durationMinutes }
        val durMed = linearMedian(durations)
        val durMad = linearMedian(durations.map { abs(it - durMed) })

        val weekdayMids = points.filter { !it.isWeekend }.map { p ->
            val dur = wrapMinutes(p.wakeMinutes - p.bedtimeMinutes)
            wrapMinutes(p.bedtimeMinutes + dur / 2)
        }
        val weekendMids = points.filter { it.isWeekend }.map { p ->
            val dur = wrapMinutes(p.wakeMinutes - p.bedtimeMinutes)
            wrapMinutes(p.bedtimeMinutes + dur / 2)
        }
        val weekendShift = if (weekdayMids.size >= 2 && weekendMids.isNotEmpty()) {
            abs(circularDiffMinutes(circularMeanMinutes(weekendMids), circularMeanMinutes(weekdayMids)))
        } else {
            null
        }

        return SleepRegularitySummary(
            windowDays = totalDays,
            validNightsCount = points.size,
            requiredNights = requiredNights,
            hasSufficientData = points.size >= requiredNights,
            coveragePct = coverage,
            typicalBedtimeLabel = formatClock(bedMed),
            typicalWakeLabel = formatClock(wakeMed),
            sleepMidpointLabel = formatClock(midMed),
            bedtimeVariabilityMin = bedMad,
            wakeVariabilityMin = wakeMad,
            durationVariabilityMin = durMad,
            weekendShiftMin = weekendShift,
            nightlyPoints = points,
            socialJetlagMinutes = weekendShift
        )
    }

    private fun evaluateWarnings(
        report7d: SleepHealthReport,
        recentSessions7d: List<SleepSessionEntity>,
        recentMoods7d: List<MoodEntryEntity>,
        soundEventsBySession: Map<Long, List<SoundEventEntity>>,
        targetSleepMinutes: Int,
        latestEstimatedDebtMinutes: Int,
        dismissedEpochByType: Map<String, Long>,
        todayEpochDay: Long
    ): List<SleepHealthWarning> {
        val warnings = mutableListOf<SleepHealthWarning>()

        if (latestEstimatedDebtMinutes >= 300) {
            warnings += SleepHealthWarning(
                type = SleepWarningType.HIGH_DEBT_SAFETY,
                severity = WarningSeverity.ATTENTION,
                title = "Lưu ý an toàn khi nợ ngủ cao",
                message = "Ước tính nợ ngủ đang ở mức cao (${fmtHm(latestEstimatedDebtMinutes)}). Hãy thận trọng khi lái xe đường dài hoặc vận hành máy móc (chỉ là cảnh báo wellness, không mang tính chẩn đoán).",
                evidenceSummary = "Nợ ngủ tích lũy ước tính ${fmtHm(latestEstimatedDebtMinutes)}",
                confidencePct = min(90, 50 + report7d.validNightsCount * 5),
                observedDays = report7d.validNightsCount,
                isLowConfidence = report7d.validNightsCount < 5
            )
        }

        val validNights = recentSessions7d.filter {
            !it.isIncomplete &&
                !it.isDemo &&
                it.sessionType == SessionType.NIGHT &&
                it.sleepDurationMs > 0L
        }
        if (validNights.size < 5) {
            return warnings.filter { warning ->
                val dismissedDay = dismissedEpochByType[warning.type.name]
                dismissedDay == null || (todayEpochDay - dismissedDay) >= 3L
            }
        }

        val shortCount = validNights.count {
            (it.sleepDurationMs / 60_000L).toInt() < targetSleepMinutes - 45
        }
        if (shortCount >= 4) {
            warnings += SleepHealthWarning(
                type = SleepWarningType.SHORT_DURATION,
                severity = WarningSeverity.ATTENTION,
                title = "Thời lượng ngủ dưới mục tiêu",
                message = "Bạn thường ngủ ít hơn mục tiêu cá nhân trong các đêm gần đây.",
                evidenceSummary = "$shortCount/${validNights.size} đêm < ${fmtHm(targetSleepMinutes - 45)} (TB ${fmtHm(report7d.avgSleepMinutes)})",
                confidencePct = min(92, 65 + validNights.size * 4),
                observedDays = validNights.size,
                isLowConfidence = report7d.coveragePct < 70
            )
        }

        if (report7d.regularity.hasSufficientData && report7d.regularity.bedtimeVariabilityMin >= 45) {
            warnings += SleepHealthWarning(
                type = SleepWarningType.IRREGULAR_SCHEDULE,
                severity = WarningSeverity.INFO,
                title = "Lịch ngủ thay đổi giữa các ngày",
                message = "Giờ ngủ của bạn đang dao động khá nhiều giữa các ngày trong tuần.",
                evidenceSummary = "Dao động ±${report7d.regularity.bedtimeVariabilityMin}p quanh ${report7d.regularity.typicalBedtimeLabel}",
                confidencePct = min(90, 62 + validNights.size * 4),
                observedDays = validNights.size,
                isLowConfidence = report7d.coveragePct < 70
            )
        }

        val fragmentedCount = validNights.count {
            it.trackingMode != TrackingMode.MANUAL && (it.awakeDurationMs / 60_000L) >= 30L
        }
        if (fragmentedCount >= 3) {
            warnings += SleepHealthWarning(
                type = SleepWarningType.FRAGMENTED_SLEEP,
                severity = WarningSeverity.ATTENTION,
                title = "Ghi nhận thức giữa đêm lặp lại",
                message = "Ứng dụng ghi nhận nhiều khoảng thức giữa đêm; cảm biến có thể bị ảnh hưởng bởi tiếng động phòng hoặc chuyển động nhẹ.",
                evidenceSummary = "$fragmentedCount/${validNights.size} đêm có WASO ước tính ≥ 30 phút",
                confidencePct = 68,
                observedDays = validNights.size,
                isLowConfidence = true
            )
        }

        val validIds = validNights.map { it.id }.toSet()
        val lowScoreFromSession = validNights.count { (it.sleepRating ?: 5) <= 2 }
        val lowScoreFromMood = recentMoods7d.count { it.sessionId in validIds && it.morningEnergyScore <= 2 }
        val lowRestCount = maxOf(lowScoreFromSession, lowScoreFromMood)
        if (lowRestCount >= 3) {
            warnings += SleepHealthWarning(
                type = SleepWarningType.LOW_RESTORATION,
                severity = WarningSeverity.INFO,
                title = "Cảm giác chưa hồi phục buổi sáng",
                message = "Bạn có thể cần chú ý đến cảm giác buồn ngủ ban ngày. Nếu kéo dài, hãy cân nhắc trao đổi với chuyên gia y tế.",
                evidenceSummary = "Ghi nhận $lowRestCount sáng cảm thấy mệt (điểm ≤ 2/5)",
                confidencePct = 82,
                observedDays = lowRestCount,
                isLowConfidence = false
            )
        }

        val snoringNights = validNights.count { session ->
            val events = soundEventsBySession[session.id].orEmpty()
            events.count { it.category == SoundCategory.SNORING } >= 5
        }
        if (snoringNights >= 3) {
            warnings += SleepHealthWarning(
                type = SleepWarningType.NOCTURNAL_SOUND_SIGNAL,
                severity = WarningSeverity.INFO,
                title = "Tín hiệu âm thanh ngáy lặp lại",
                message = "Âm thanh giống tiếng ngáy được ghi nhận lặp lại ban đêm (chỉ là tín hiệu âm thanh ước tính, không phải chẩn đoán y khoa).",
                evidenceSummary = "$snoringNights/${validNights.size} đêm có ≥ 5 cụm tín hiệu âm thanh",
                confidencePct = 64,
                observedDays = snoringNights,
                isLowConfidence = true
            )
        }

        return warnings.filter { warning ->
            val dismissedDay = dismissedEpochByType[warning.type.name]
            dismissedDay == null || (todayEpochDay - dismissedDay) >= 3L
        }
    }

    private fun circularMeanMinutes(minutesList: List<Int>): Int {
        if (minutesList.isEmpty()) return 0
        var sinSum = 0.0
        var cosSum = 0.0
        for (m in minutesList) {
            val rad = (m.toDouble() / MINUTES_IN_DAY) * 2.0 * PI
            sinSum += sin(rad)
            cosSum += cos(rad)
        }
        var angle = atan2(sinSum / minutesList.size, cosSum / minutesList.size)
        if (angle < 0.0) angle += 2.0 * PI
        return wrapMinutes(((angle / (2.0 * PI)) * MINUTES_IN_DAY).roundToInt())
    }

    private fun linearMedian(values: List<Int>): Int {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            ((sorted[mid - 1] + sorted[mid]) / 2.0).roundToInt()
        }
    }

    private fun wrapMinutes(min: Int): Int =
        ((min % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY

    private fun formatClock(min: Int): String {
        val m = wrapMinutes(min)
        return String.format("%02d:%02d", m / 60, m % 60)
    }

    private fun fmtHm(mins: Int): String = "${mins / 60}h ${mins % 60}p"

    private fun isRestDay(dayOfWeek: DayOfWeek, restDaysBitmask: Int): Boolean {
        val bit = dayOfWeek.ordinal
        return (restDaysBitmask and (1 shl bit)) != 0
    }

    companion object {
        private const val MINUTES_IN_DAY = 1440
    }
}
