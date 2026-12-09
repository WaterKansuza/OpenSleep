package org.opensleep.app.service.alarm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import org.opensleep.app.data.local.db.DebtStatusLevel
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesSource
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepDebtEngine
import org.opensleep.app.domain.model.AnchorSleepWindow
import org.opensleep.app.domain.model.BedtimeRecommendation
import org.opensleep.app.domain.model.LightExposureGuidance
import org.opensleep.app.domain.model.RecoveryPlan
import org.opensleep.app.domain.model.RecoveryStrategy
import org.opensleep.app.domain.model.StrategicNapAdvice
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Deep SleepSchedule module: owns wake/bedtime planning, debt recovery strategy,
 * alarm scheduling/snooze/cancellation, debt-adjusted Bedtime Reminder synchronization,
 * caffeine cutoff, work-night shifts, anchor sleep, and full boot restoration.
 */
@Singleton
class SleepScheduleManager(
    private val alarmClock: AlarmClockPort,
    private val alarmStore: AlarmConfigStore,
    private val sleepRecordRepository: SleepRecordRepository,
    private val preferencesSource: UserPreferencesSource,
    private val sleepDebtEngine: SleepDebtEngine,
    private val nowProvider: () -> ZonedDateTime = ZonedDateTime::now
) {
    @Inject
    constructor(
        alarmClock: AlarmClockPort,
        alarmStore: AlarmConfigStore,
        sleepRecordRepository: SleepRecordRepository,
        preferencesSource: UserPreferencesSource,
        sleepDebtEngine: SleepDebtEngine
    ) : this(
        alarmClock = alarmClock,
        alarmStore = alarmStore,
        sleepRecordRepository = sleepRecordRepository,
        preferencesSource = preferencesSource,
        sleepDebtEngine = sleepDebtEngine,
        nowProvider = ZonedDateTime::now
    )

    init {
        sleepRecordRepository.addOnDebtRecalculatedListener {
            syncBedtimeReminder()
            syncCaffeineCutoffReminder()
        }
    }

    fun observeAlarms(): Flow<List<AlarmConfigEntity>> = alarmStore.observeAlarms()

    suspend fun getAlarmById(alarmId: Long): AlarmConfigEntity? = alarmStore.getAlarmById(alarmId)

    fun canScheduleExact(): Boolean = alarmClock.canScheduleExact()

    fun computeRecommendation(
        prefs: UserPreferencesState,
        personalSleepNeedMinutes: Int,
        recentSessions: List<SleepSessionEntity>,
        estimatedDebtMinutes: Int,
        today: LocalDate = nowProvider().toLocalDate(),
        debtStatusLevel: DebtStatusLevel = DebtStatusLevel.OPTIMAL,
        typicalWakeMinutesOfDay: Int = -1
    ): BedtimeRecommendation {
        val tomorrow = today.plusDays(1)
        val dayBit = tomorrow.dayOfWeek.ordinal
        val isRestDayTomorrow = (prefs.restDaysBitmask and (1 shl dayBit)) != 0
        val useRestSchedule = prefs.weekendScheduleEnabled && isRestDayTomorrow

        val targetHour = if (useRestSchedule) prefs.weekendWakeHour else prefs.weekdayWakeHour
        val targetMin = if (useRestSchedule) prefs.weekendWakeMinute else prefs.weekdayWakeMinute
        val targetWakeMinOfDay = targetHour.coerceIn(0, 23) * 60 + targetMin.coerceIn(0, 59)

        val latencySamples = recentSessions
            .asSequence()
            .filter {
                !it.isIncomplete &&
                    !it.isDemo &&
                    it.sessionType == SessionType.NIGHT &&
                    it.trackingMode != TrackingMode.MANUAL &&
                    it.asleepTimeMs > it.startTimeMs
            }
            .map { ((it.asleepTimeMs - it.startTimeMs) / 60_000L).toInt() }
            .filter { it in 1..120 }
            .toList()
            .takeLast(14)

        val hasEnoughLatency = latencySamples.size >= 3
        val estimatedLatency = if (hasEnoughLatency) {
            linearMedian(latencySamples)
        } else {
            prefs.defaultLatencyFallbackMin.coerceIn(5, 45)
        }

        val workEndMin = prefs.workNightEndHour.coerceIn(0, 23) * 60 + prefs.workNightEndMinute.coerceIn(0, 59)
        val effectiveWakeMinOfDay = if (prefs.workNightEnabled) {
            wrapMinutes(workEndMin + 15 + estimatedLatency + personalSleepNeedMinutes)
        } else {
            targetWakeMinOfDay
        }

        val baseBedtimeMin = when {
            prefs.workNightEnabled -> wrapMinutes(workEndMin + 15)
            prefs.customBedtimeEnabled ->
                prefs.customBedtimeHour.coerceIn(0, 23) * 60 + prefs.customBedtimeMinute.coerceIn(0, 59)
            else -> wrapMinutes(effectiveWakeMinOfDay - personalSleepNeedMinutes - estimatedLatency)
        }

        val effectiveDebtLevel = if (debtStatusLevel == DebtStatusLevel.OPTIMAL && estimatedDebtMinutes >= 120) {
            sleepDebtEngine.classifyDebtLevel(estimatedDebtMinutes)
        } else {
            debtStatusLevel
        }

        val effectiveTypicalWake = if (typicalWakeMinutesOfDay >= 0) typicalWakeMinutesOfDay else effectiveWakeMinOfDay
        val recoveryPlan = computeRecoveryPlan(
            debtStatusLevel = effectiveDebtLevel,
            cumulativeDebtMinutes = estimatedDebtMinutes,
            typicalWakeMinutesOfDay = effectiveTypicalWake,
            isRestDay = isRestDayTomorrow
        )

        val adjustedBedtimeMin = if (!prefs.customBedtimeEnabled && !prefs.workNightEnabled) {
            wrapMinutes(baseBedtimeMin - recoveryPlan.extraBedtimeMinutes)
        } else {
            baseBedtimeMin
        }

        val plannedSleepMinutes = wrapMinutes(effectiveWakeMinOfDay - baseBedtimeMin)
        val debtSuggestion = recoveryPlan.summaryText.takeIf {
            recoveryPlan.recoveryStrategy != RecoveryStrategy.MAINTAIN
        }

        val repaymentPlan = sleepDebtEngine.computeCappedRepaymentPlan(estimatedDebtMinutes)
        val caffeineCutoffMin = wrapMinutes(adjustedBedtimeMin - prefs.caffeineCutoffHoursBeforeBed.coerceIn(4, 12) * 60)
        val lightGuidance = LightExposureGuidance(
            avoidBrightLightStartMin = wrapMinutes(adjustedBedtimeMin - 90),
            seekBrightLightStartMin = effectiveWakeMinOfDay,
            seekBrightLightEndMin = wrapMinutes(effectiveWakeMinOfDay + 45)
        )
        val strategicNap = computeStrategicNapAdvice(
            prefs = prefs,
            cumulativeDebtMinutes = estimatedDebtMinutes,
            effectiveTypicalWake = effectiveTypicalWake,
            adjustedBedtimeMin = adjustedBedtimeMin
        )
        val anchorWindow = if (prefs.anchorSleepEnabled) {
            val anchorStart = prefs.anchorStartHour.coerceIn(0, 23) * 60 + prefs.anchorStartMinute.coerceIn(0, 59)
            val anchorEnd = wrapMinutes(anchorStart + 240)
            val overlaps = sleepDebtEngine.isMinuteInCircularRange(anchorStart, adjustedBedtimeMin, effectiveWakeMinOfDay) ||
                sleepDebtEngine.isMinuteInCircularRange(anchorEnd, adjustedBedtimeMin, effectiveWakeMinOfDay)
            AnchorSleepWindow(
                enabled = true,
                startMin = anchorStart,
                endMin = anchorEnd,
                isOverlappingPlannedSleep = overlaps
            )
        } else {
            null
        }

        return BedtimeRecommendation(
            recommendedBedtimeMinutesOfDay = baseBedtimeMin,
            recommendedBedtimeLabel = formatClock(baseBedtimeMin),
            targetWakeMinutesOfDay = effectiveWakeMinOfDay,
            targetWakeLabel = formatClock(effectiveWakeMinOfDay),
            plannedSleepMinutes = plannedSleepMinutes,
            isCustomBedtimeActive = prefs.customBedtimeEnabled && !prefs.workNightEnabled,
            isWeekendScheduleApplied = useRestSchedule && !prefs.workNightEnabled,
            personalSleepNeedMinutes = personalSleepNeedMinutes,
            estimatedLatencyMinutes = estimatedLatency,
            isLatencyEstimatedDefault = !hasEnoughLatency,
            debtRecoverySuggestion = debtSuggestion,
            recoveryPlan = recoveryPlan,
            adjustedBedtimeMinutesOfDay = adjustedBedtimeMin,
            repaymentPlanDays = repaymentPlan,
            caffeineCutoffMinutesOfDay = caffeineCutoffMin,
            lightGuidance = lightGuidance,
            strategicNap = strategicNap,
            anchorWindow = anchorWindow,
            isWorkNightApplied = prefs.workNightEnabled
        )
    }

    suspend fun scheduleAlarm(alarm: AlarmConfigEntity): Long? {
        if (!alarm.isEnabled) {
            alarmClock.cancelAlarm(alarm.id)
            return null
        }

        val now = nowProvider()
        val triggerTimeMs = computeNextTriggerMillis(alarm, now)
        val currentDebt = sleepRecordRepository.getLatestDebtMinutes()
        val effectiveSmartWindow = sleepDebtEngine.computeDebtAwareSmartWindow(
            baseWindowMinutes = alarm.smartWindowMinutes,
            debtAwareOverride = alarm.debtAwareOverride,
            cumulativeDebtMinutes = currentDebt
        )

        alarmClock.scheduleHardAlarm(alarm.id, triggerTimeMs, isSnooze = false)

        if (effectiveSmartWindow > 0) {
            val smartStartMs = triggerTimeMs - effectiveSmartWindow * 60_000L
            if (smartStartMs > now.toInstant().toEpochMilli()) {
                alarmClock.scheduleSmartWindow(alarm.id, smartStartMs)
            }
        } else {
            alarmClock.cancelSmartWindow(alarm.id)
        }

        return triggerTimeMs
    }

    suspend fun scheduleNightAlarm(
        wakeHour: Int,
        wakeMinute: Int,
        smartWakeEnabled: Boolean
    ): Long {
        val existingId = alarmStore.observeAlarms().firstOrNull()
            ?.firstOrNull { it.label == NIGHT_ALARM_LABEL }?.id ?: 0L
        val alarm = AlarmConfigEntity(
            id = existingId,
            label = NIGHT_ALARM_LABEL,
            hour = wakeHour,
            minute = wakeMinute,
            isEnabled = true,
            smartWindowMinutes = if (smartWakeEnabled) 30 else 0,
            debtAwareOverride = true
        )
        val alarmId = alarmStore.upsertAlarm(alarm)
        scheduleAlarm(alarm.copy(id = alarmId))
        return alarmId
    }

    suspend fun saveCustomAlarm(alarm: AlarmConfigEntity): Long {
        val alarmId = alarmStore.upsertAlarm(alarm)
        val saved = alarm.copy(id = alarmId)
        if (saved.isEnabled) {
            scheduleAlarm(saved)
        } else {
            alarmClock.cancelAlarm(alarmId)
        }
        return alarmId
    }

    suspend fun toggleAlarm(alarm: AlarmConfigEntity, enabled: Boolean) {
        val updated = alarm.copy(isEnabled = enabled)
        alarmStore.upsertAlarm(updated)
        scheduleAlarm(updated)
    }

    suspend fun deleteAlarm(alarm: AlarmConfigEntity) {
        alarmClock.cancelAlarm(alarm.id)
        alarmStore.deleteAlarm(alarm)
    }

    fun scheduleSnooze(alarmId: Long, snoozeMinutes: Int = 9) {
        val triggerMs = nowProvider().toInstant().toEpochMilli() + snoozeMinutes * 60_000L
        alarmClock.scheduleHardAlarm(alarmId, triggerMs, isSnooze = true)
    }

    fun cancelAlarm(alarmId: Long) {
        alarmClock.cancelAlarm(alarmId)
    }

    suspend fun rescheduleRecurringIfNeeded(alarmId: Long) {
        val alarm = alarmStore.getAlarmById(alarmId)
        if (alarm != null && alarm.daysOfWeekBitmask != 0) {
            scheduleAlarm(alarm)
        }
    }

    suspend fun syncBedtimeReminder(
        today: LocalDate = nowProvider().toLocalDate(),
        forNextDay: Boolean = false
    ) {
        val prefs = preferencesSource.getSnapshot()
        if (!prefs.bedtimeReminderEnabled) {
            alarmClock.cancelBedtimeReminder()
            return
        }

        val profile = sleepRecordRepository.getProfile()
        val todayEpoch = today.toEpochDay()
        val sessions = sleepRecordRepository.getRecentRealSessions(todayEpoch - 21, todayEpoch)
        val latestDebt = sleepRecordRepository.getLatestDebtMinutes()
        val debtLevel = sleepDebtEngine.classifyDebtLevel(latestDebt)

        val rec = computeRecommendation(
            prefs = prefs,
            personalSleepNeedMinutes = sleepRecordRepository.resolveActiveSleepNeedMinutes(profile),
            recentSessions = sessions,
            estimatedDebtMinutes = latestDebt,
            today = today,
            debtStatusLevel = debtLevel,
            typicalWakeMinutesOfDay = profile.typicalWakeMinutesOfDay
        )

        val leadMin = prefs.windDownLeadMinutes.coerceIn(30, 60)
        val targetBedtimeMin = rec.adjustedBedtimeMinutesOfDay
        val reminderMinutes = wrapMinutes(targetBedtimeMin - leadMin)
        val hour = reminderMinutes / 60
        val minute = reminderMinutes % 60
        val bedtimeLabel = formatClock(targetBedtimeMin)

        val now = nowProvider()
        var target = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        } else if (forNextDay && target.toLocalDate() == now.toLocalDate()) {
            target = target.plusDays(1)
        }

        alarmClock.scheduleBedtimeReminder(target.toInstant().toEpochMilli(), bedtimeLabel)
    }

    suspend fun scheduleWindDownSnooze(snoozeMinutes: Int = 15) {
        val prefs = preferencesSource.getSnapshot()
        if (!prefs.bedtimeReminderEnabled) return
        val now = nowProvider()
        val triggerMs = now.toInstant().toEpochMilli() + snoozeMinutes.coerceIn(5, 60) * 60_000L
        val targetTime = now.plusMinutes(snoozeMinutes.toLong())
        val label = formatClock(targetTime.hour * 60 + targetTime.minute)
        alarmClock.scheduleBedtimeReminder(triggerMs, label)
    }

    suspend fun syncCaffeineCutoffReminder(
        today: LocalDate = nowProvider().toLocalDate(),
        forNextDay: Boolean = false
    ) {
        val prefs = preferencesSource.getSnapshot()
        if (!prefs.caffeineReminderEnabled) {
            alarmClock.cancelCaffeineCutoffReminder()
            return
        }
        val profile = sleepRecordRepository.getProfile()
        val todayEpoch = today.toEpochDay()
        val sessions = sleepRecordRepository.getRecentRealSessions(todayEpoch - 21, todayEpoch)
        val latestDebt = sleepRecordRepository.getLatestDebtMinutes()
        val debtLevel = sleepDebtEngine.classifyDebtLevel(latestDebt)

        val rec = computeRecommendation(
            prefs = prefs,
            personalSleepNeedMinutes = sleepRecordRepository.resolveActiveSleepNeedMinutes(profile),
            recentSessions = sessions,
            estimatedDebtMinutes = latestDebt,
            today = today,
            debtStatusLevel = debtLevel,
            typicalWakeMinutesOfDay = profile.typicalWakeMinutesOfDay
        )
        val cutoffMin = rec.caffeineCutoffMinutesOfDay ?: return
        val hour = cutoffMin / 60
        val minute = cutoffMin % 60
        val bedtimeLabel = formatClock(rec.adjustedBedtimeMinutesOfDay)

        val now = nowProvider()
        var target = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        } else if (forNextDay && target.toLocalDate() == now.toLocalDate()) {
            target = target.plusDays(1)
        }
        alarmClock.scheduleCaffeineCutoffReminder(target.toInstant().toEpochMilli(), bedtimeLabel)
    }

    suspend fun restoreAllOnBoot() {
        alarmStore.getEnabledAlarms().forEach { scheduleAlarm(it) }
        syncBedtimeReminder()
        syncCaffeineCutoffReminder()
    }

    private fun computeStrategicNapAdvice(
        prefs: UserPreferencesState,
        cumulativeDebtMinutes: Int,
        effectiveTypicalWake: Int,
        adjustedBedtimeMin: Int
    ): StrategicNapAdvice? {
        if (cumulativeDebtMinutes < 120 && !prefs.workNightEnabled) return null
        val durationMin = when {
            cumulativeDebtMinutes >= 420 -> 90
            cumulativeDebtMinutes >= 240 -> 25
            else -> 20
        }
        val windowStart = wrapMinutes(effectiveTypicalWake + 390) // +6.5h
        val windowEnd = wrapMinutes(windowStart + durationMin + 60)
        val cutoffMin = wrapMinutes(adjustedBedtimeMin - 360) // 6h before bedtime
        val hoursToBedFromWindow = wrapMinutes(adjustedBedtimeMin - windowEnd)
        val tooClose = hoursToBedFromWindow < 300 // < 5h before bed
        val reasonKey = when {
            prefs.workNightEnabled -> "PROPHYLACTIC_WORK_NIGHT"
            durationMin == 90 -> "FULL_CYCLE_HIGH_DEBT"
            else -> "POWER_NAP_RECOVERY"
        }
        return StrategicNapAdvice(
            recommendedDurationMin = durationMin,
            windowStartMin = windowStart,
            windowEndMin = windowEnd,
            cutoffBeforeBedMin = cutoffMin,
            isTooCloseToBedtime = tooClose,
            reasonKey = reasonKey
        )
    }

    internal fun computeNextTriggerMillis(
        alarm: AlarmConfigEntity,
        now: ZonedDateTime = nowProvider()
    ): Long {
        var candidate = now.withHour(alarm.hour).withMinute(alarm.minute).withSecond(0).withNano(0)
        if (!candidate.isAfter(now)) {
            candidate = candidate.plusDays(1)
        }

        if (alarm.daysOfWeekBitmask == 0) {
            return candidate.toInstant().toEpochMilli()
        }

        for (offset in 0..7) {
            val check = candidate.plusDays(offset.toLong())
            val dayBit = dayOfWeekToBit(check.dayOfWeek)
            if ((alarm.daysOfWeekBitmask and (1 shl dayBit)) != 0) {
                return check.toInstant().toEpochMilli()
            }
        }
        return candidate.toInstant().toEpochMilli()
    }

    private fun computeRecoveryPlan(
        debtStatusLevel: DebtStatusLevel,
        cumulativeDebtMinutes: Int,
        typicalWakeMinutesOfDay: Int,
        isRestDay: Boolean
    ): RecoveryPlan {
        val napWindowStart = wrapMinutes(typicalWakeMinutesOfDay + 390)
        val napWindowEnd = wrapMinutes(typicalWakeMinutesOfDay + 480)

        return when (debtStatusLevel) {
            DebtStatusLevel.OPTIMAL -> RecoveryPlan(
                extraBedtimeMinutes = 0,
                napRecommendationMin = 0,
                napWindowStartMin = napWindowStart,
                napWindowEndMin = napWindowEnd,
                weekendSleepCapMin = 0,
                summaryText = "Nợ ngủ ổn định — duy trì nhịp giấc ngủ hiện tại.",
                recoveryStrategy = RecoveryStrategy.MAINTAIN
            )

            DebtStatusLevel.MILD -> RecoveryPlan(
                extraBedtimeMinutes = 15,
                napRecommendationMin = 20,
                napWindowStartMin = napWindowStart,
                napWindowEndMin = napWindowEnd,
                weekendSleepCapMin = if (isRestDay) 60 else 0,
                summaryText = buildString {
                    append("Nợ ngủ nhẹ · Đề xuất ngủ sớm hơn 15 phút tối nay")
                    if (cumulativeDebtMinutes >= 150) {
                        append(" + Power Nap 20p buổi trưa")
                    }
                    append(".")
                },
                recoveryStrategy = RecoveryStrategy.MICRO_REPAY
            )

            DebtStatusLevel.HIGH -> {
                val extraMin = min(25, cumulativeDebtMinutes / 20)
                RecoveryPlan(
                    extraBedtimeMinutes = extraMin,
                    napRecommendationMin = 25,
                    napWindowStartMin = napWindowStart,
                    napWindowEndMin = napWindowEnd,
                    weekendSleepCapMin = if (isRestDay) 90 else 0,
                    summaryText = "Nợ ngủ cao · Nên ngủ sớm thêm ${extraMin}p + Power Nap 25p" +
                        (if (isRestDay) " · Nghỉ cuối tuần không ngủ bù quá 90p." else "."),
                    recoveryStrategy = RecoveryStrategy.ACTIVE_REPAY
                )
            }

            DebtStatusLevel.CRITICAL -> RecoveryPlan(
                extraBedtimeMinutes = 30,
                napRecommendationMin = 25,
                napWindowStartMin = napWindowStart,
                napWindowEndMin = napWindowEnd,
                weekendSleepCapMin = if (isRestDay) 90 else 0,
                summaryText = "⚠ Nợ ngủ nghiêm trọng · Ưu tiên ngủ sớm ngay tối nay. " +
                    "Hiệu suất nhận thức đang suy giảm rõ rệt.",
                recoveryStrategy = RecoveryStrategy.CRITICAL_REST
            )
        }
    }

    private fun dayOfWeekToBit(day: DayOfWeek): Int = when (day) {
        DayOfWeek.MONDAY -> 0
        DayOfWeek.TUESDAY -> 1
        DayOfWeek.WEDNESDAY -> 2
        DayOfWeek.THURSDAY -> 3
        DayOfWeek.FRIDAY -> 4
        DayOfWeek.SATURDAY -> 5
        DayOfWeek.SUNDAY -> 6
    }

    private fun formatClock(minutesOfDay: Int): String {
        val m = wrapMinutes(minutesOfDay)
        return String.format("%02d:%02d", m / 60, m % 60)
    }

    private fun wrapMinutes(min: Int): Int =
        ((min % MINUTES_IN_DAY) + MINUTES_IN_DAY) % MINUTES_IN_DAY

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

    companion object {
        private const val MINUTES_IN_DAY = 1440
        private const val NIGHT_ALARM_LABEL = "Báo thức ngủ đêm"
    }
}
