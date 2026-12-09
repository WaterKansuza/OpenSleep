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
import org.opensleep.app.domain.model.BedtimeRecommendation
import org.opensleep.app.domain.model.RecoveryPlan
import org.opensleep.app.domain.model.RecoveryStrategy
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
 * and full boot restoration.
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
        sleepRecordRepository.onDebtRecalculated = { syncBedtimeReminder() }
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

        val baseBedtimeMin = if (prefs.customBedtimeEnabled) {
            prefs.customBedtimeHour.coerceIn(0, 23) * 60 + prefs.customBedtimeMinute.coerceIn(0, 59)
        } else {
            wrapMinutes(targetWakeMinOfDay - personalSleepNeedMinutes - estimatedLatency)
        }

        val effectiveDebtLevel = if (debtStatusLevel == DebtStatusLevel.OPTIMAL && estimatedDebtMinutes >= 120) {
            sleepDebtEngine.classifyDebtLevel(estimatedDebtMinutes)
        } else {
            debtStatusLevel
        }

        val effectiveTypicalWake = if (typicalWakeMinutesOfDay >= 0) typicalWakeMinutesOfDay else targetWakeMinOfDay
        val recoveryPlan = computeRecoveryPlan(
            debtStatusLevel = effectiveDebtLevel,
            cumulativeDebtMinutes = estimatedDebtMinutes,
            typicalWakeMinutesOfDay = effectiveTypicalWake,
            isRestDay = isRestDayTomorrow
        )

        val adjustedBedtimeMin = if (!prefs.customBedtimeEnabled) {
            wrapMinutes(baseBedtimeMin - recoveryPlan.extraBedtimeMinutes)
        } else {
            baseBedtimeMin
        }

        val plannedSleepMinutes = wrapMinutes(targetWakeMinOfDay - baseBedtimeMin)
        val debtSuggestion = recoveryPlan.summaryText.takeIf {
            recoveryPlan.recoveryStrategy != RecoveryStrategy.MAINTAIN
        }

        return BedtimeRecommendation(
            recommendedBedtimeMinutesOfDay = baseBedtimeMin,
            recommendedBedtimeLabel = formatClock(baseBedtimeMin),
            targetWakeMinutesOfDay = targetWakeMinOfDay,
            targetWakeLabel = formatClock(targetWakeMinOfDay),
            plannedSleepMinutes = plannedSleepMinutes,
            isCustomBedtimeActive = prefs.customBedtimeEnabled,
            isWeekendScheduleApplied = useRestSchedule,
            personalSleepNeedMinutes = personalSleepNeedMinutes,
            estimatedLatencyMinutes = estimatedLatency,
            isLatencyEstimatedDefault = !hasEnoughLatency,
            debtRecoverySuggestion = debtSuggestion,
            recoveryPlan = recoveryPlan,
            adjustedBedtimeMinutesOfDay = adjustedBedtimeMin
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

    suspend fun syncBedtimeReminder(today: LocalDate = nowProvider().toLocalDate()) {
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

        val targetBedtimeMin = rec.adjustedBedtimeMinutesOfDay
        val reminderMinutes = wrapMinutes(targetBedtimeMin - 30)
        val hour = reminderMinutes / 60
        val minute = reminderMinutes % 60
        val bedtimeLabel = formatClock(targetBedtimeMin)

        val now = nowProvider()
        var target = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }

        alarmClock.scheduleBedtimeReminder(target.toInstant().toEpochMilli(), bedtimeLabel)
    }

    suspend fun restoreAllOnBoot() {
        alarmStore.getEnabledAlarms().forEach { scheduleAlarm(it) }
        syncBedtimeReminder()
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
