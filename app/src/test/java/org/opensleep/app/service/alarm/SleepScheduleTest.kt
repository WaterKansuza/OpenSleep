package org.opensleep.app.service.alarm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.DebtStatusLevel
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.repository.InMemorySleepRecordStore
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesSource
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepDebtEngine
import org.opensleep.app.domain.model.RecoveryStrategy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

private class FakeAlarmClockPort : AlarmClockPort {
    data class ScheduledAlarmCall(val alarmId: Long, val triggerTimeMs: Long, val isSnooze: Boolean)
    data class ScheduledSmartCall(val alarmId: Long, val smartStartMs: Long)
    data class ScheduledReminderCall(val triggerTimeMs: Long, val bedtimeLabel: String)

    val hardAlarms = mutableListOf<ScheduledAlarmCall>()
    val smartWindows = mutableListOf<ScheduledSmartCall>()
    val cancelledAlarms = mutableListOf<Long>()
    val cancelledSmartWindows = mutableListOf<Long>()
    val reminders = mutableListOf<ScheduledReminderCall>()
    var reminderCancelCount = 0
    val caffeineReminders = mutableListOf<ScheduledReminderCall>()
    var caffeineCancelCount = 0

    override fun canScheduleExact(): Boolean = true

    override fun scheduleHardAlarm(alarmId: Long, triggerTimeMs: Long, isSnooze: Boolean) {
        hardAlarms += ScheduledAlarmCall(alarmId, triggerTimeMs, isSnooze)
    }

    override fun scheduleSmartWindow(alarmId: Long, smartStartMs: Long) {
        smartWindows += ScheduledSmartCall(alarmId, smartStartMs)
    }

    override fun cancelAlarm(alarmId: Long) {
        cancelledAlarms += alarmId
    }

    override fun cancelSmartWindow(alarmId: Long) {
        cancelledSmartWindows += alarmId
    }

    override fun scheduleBedtimeReminder(triggerTimeMs: Long, bedtimeLabel: String) {
        reminders += ScheduledReminderCall(triggerTimeMs, bedtimeLabel)
    }

    override fun cancelBedtimeReminder() {
        reminderCancelCount++
    }

    override fun scheduleCaffeineCutoffReminder(triggerTimeMs: Long, bedtimeLabel: String) {
        caffeineReminders += ScheduledReminderCall(triggerTimeMs, bedtimeLabel)
    }

    override fun cancelCaffeineCutoffReminder() {
        caffeineCancelCount++
    }
}

private class InMemoryAlarmConfigStore : AlarmConfigStore {
    private val alarmsFlow = MutableStateFlow<List<AlarmConfigEntity>>(emptyList())
    private var nextId = 1L

    override fun observeAlarms(): Flow<List<AlarmConfigEntity>> = alarmsFlow

    override suspend fun getEnabledAlarms(): List<AlarmConfigEntity> =
        alarmsFlow.value.filter { it.isEnabled }

    override suspend fun getAlarmById(alarmId: Long): AlarmConfigEntity? =
        alarmsFlow.value.firstOrNull { it.id == alarmId }

    override suspend fun upsertAlarm(alarm: AlarmConfigEntity): Long {
        val id = if (alarm.id > 0L) {
            nextId = maxOf(nextId, alarm.id + 1)
            alarm.id
        } else {
            nextId++
        }
        val stored = alarm.copy(id = id)
        alarmsFlow.value = alarmsFlow.value.filterNot { it.id == id } + stored
        return id
    }

    override suspend fun deleteAlarm(alarm: AlarmConfigEntity) {
        alarmsFlow.value = alarmsFlow.value.filterNot { it.id == alarm.id }
    }
}

private class FakeUserPreferencesSource(
    initial: UserPreferencesState = UserPreferencesState()
) : UserPreferencesSource {
    val flow = MutableStateFlow(initial)
    override val preferencesFlow: Flow<UserPreferencesState> = flow
    override suspend fun getSnapshot(): UserPreferencesState = flow.value
}

class SleepScheduleTest {

    private fun buildManager(
        clock: FakeAlarmClockPort,
        alarmStore: InMemoryAlarmConfigStore,
        recordRepo: SleepRecordRepository,
        prefsSource: FakeUserPreferencesSource,
        now: ZonedDateTime = ZonedDateTime.of(2026, 11, 18, 14, 0, 0, 0, ZoneOffset.UTC)
    ) = SleepScheduleManager(
        alarmClock = clock,
        alarmStore = alarmStore,
        sleepRecordRepository = recordRepo,
        preferencesSource = prefsSource,
        sleepDebtEngine = SleepDebtEngine(),
        nowProvider = { now }
    )

    @Test
    fun `recommendation wraps across midnight, applies rest days, and shifts bedtime for debt`() {
        val clock = FakeAlarmClockPort()
        val alarmStore = InMemoryAlarmConfigStore()
        val recordRepo = SleepRecordRepository(InMemorySleepRecordStore(), SleepDebtEngine())
        val prefsSource = FakeUserPreferencesSource()
        val manager = buildManager(clock, alarmStore, recordRepo, prefsSource)

        // 06:30 wake - 8h00 need - 15m latency = 22:15 base bedtime; HIGH debt (420m) shifts -21m -> 21:54
        val rec = manager.computeRecommendation(
            prefs = UserPreferencesState(weekdayWakeHour = 6, weekdayWakeMinute = 30, weekendScheduleEnabled = false),
            personalSleepNeedMinutes = 480,
            recentSessions = emptyList(),
            estimatedDebtMinutes = 420,
            today = LocalDate.of(2026, 11, 18),
            debtStatusLevel = DebtStatusLevel.HIGH
        )
        assertEquals("06:30", rec.targetWakeLabel)
        assertEquals("22:15", rec.recommendedBedtimeLabel)
        assertEquals(RecoveryStrategy.ACTIVE_REPAY, rec.recoveryPlan?.recoveryStrategy)
        assertEquals(21 * 60 + 54, rec.adjustedBedtimeMinutesOfDay)

        // Custom bedtime overrides debt shift; flexible rest day applies on Friday
        val customRec = manager.computeRecommendation(
            prefs = UserPreferencesState(
                weekdayWakeHour = 6,
                weekdayWakeMinute = 0,
                weekendScheduleEnabled = true,
                restDaysBitmask = 1 shl 4, // Friday
                weekendWakeHour = 8,
                weekendWakeMinute = 13,
                customBedtimeEnabled = true,
                customBedtimeHour = 23,
                customBedtimeMinute = 47
            ),
            personalSleepNeedMinutes = 480,
            recentSessions = emptyList(),
            estimatedDebtMinutes = 600,
            today = LocalDate.of(2026, 11, 19), // Thursday -> tomorrow Friday
            debtStatusLevel = DebtStatusLevel.CRITICAL
        )
        assertTrue(customRec.isWeekendScheduleApplied)
        assertTrue(customRec.isCustomBedtimeActive)
        assertEquals("23:47", customRec.recommendedBedtimeLabel)
        assertEquals(23 * 60 + 47, customRec.adjustedBedtimeMinutesOfDay)
        assertEquals(90, customRec.recoveryPlan?.weekendSleepCapMin)
    }

    @Test
    fun `bedtime reminder tracks debt-adjusted bedtime and auto-syncs on debt recalculation`() = runTest {
        val now = ZonedDateTime.of(2026, 12, 9, 14, 0, 0, 0, ZoneOffset.UTC)
        val today = now.toLocalDate()
        val clock = FakeAlarmClockPort()
        val alarmStore = InMemoryAlarmConfigStore()
        val recordRepo = SleepRecordRepository(
            store = InMemorySleepRecordStore(),
            engine = SleepDebtEngine(),
            todayEpochDayProvider = { today.toEpochDay() }
        )
        val prefsSource = FakeUserPreferencesSource(
            UserPreferencesState(
                weekdayWakeHour = 6,
                weekdayWakeMinute = 30,
                weekendScheduleEnabled = false,
                bedtimeReminderEnabled = true
            )
        )
        val manager = buildManager(clock, alarmStore, recordRepo, prefsSource, now)

        // With 0 debt: base bedtime 22:15 -> reminder at 21:30 (default 45m wind-down lead)
        manager.syncBedtimeReminder(today)
        assertEquals("22:15", clock.reminders.last().bedtimeLabel)
        val initialReminderTime = Instant.ofEpochMilli(clock.reminders.last().triggerTimeMs)
            .atZone(ZoneOffset.UTC)
            .toLocalTime()
        assertEquals(21, initialReminderTime.hour)
        assertEquals(30, initialReminderTime.minute)

        // Log 6h real sleep (120m MILD debt -> -15m extra bedtime -> 22:00 adjusted -> 21:15 reminder)
        //Note: onDebtRecalculated hook invokes syncBedtimeReminder() using nowProvider().toLocalDate()
        recordRepo.logManualSession(
            epochDay = today.toEpochDay(),
            bedHour = 0,
            bedMinute = 0,
            wakeHour = 6,
            wakeMinute = 0,
            wakeMode = WakeMode.HARD_ALARM,
            generateDemoStages = false,
            zoneId = ZoneOffset.UTC
        )

        val updatedReminder = clock.reminders.last()
        assertEquals("22:00", updatedReminder.bedtimeLabel)
        val updatedTime = Instant.ofEpochMilli(updatedReminder.triggerTimeMs)
            .atZone(ZoneOffset.UTC)
            .toLocalTime()
        assertEquals(21, updatedTime.hour)
        assertEquals(15, updatedTime.minute)
    }

    @Test
    fun `smart alarm shrinks window under debt and boot restore reschedules both alarms and reminder`() = runTest {
        val now = ZonedDateTime.of(2026, 12, 9, 14, 0, 0, 0, ZoneOffset.UTC)
        val today = now.toLocalDate()
        val clock = FakeAlarmClockPort()
        val alarmStore = InMemoryAlarmConfigStore()
        val recordRepo = SleepRecordRepository(
            store = InMemorySleepRecordStore(),
            engine = SleepDebtEngine(),
            todayEpochDayProvider = { today.toEpochDay() }
        )
        val prefsSource = FakeUserPreferencesSource(
            UserPreferencesState(
                weekdayWakeHour = 6,
                weekdayWakeMinute = 30,
                weekendScheduleEnabled = false,
                bedtimeReminderEnabled = true
            )
        )
        val manager = buildManager(clock, alarmStore, recordRepo, prefsSource, now)

        // Log 5h real sleep (180m MILD debt -> smart window shrinks 30m -> 20m)
        recordRepo.logManualSession(
            epochDay = today.toEpochDay(),
            bedHour = 1,
            bedMinute = 0,
            wakeHour = 6,
            wakeMinute = 0,
            wakeMode = WakeMode.HARD_ALARM,
            generateDemoStages = false,
            zoneId = ZoneOffset.UTC
        )

        val alarmId = manager.scheduleNightAlarm(wakeHour = 6, wakeMinute = 30, smartWakeEnabled = true)
        assertNotNull(alarmStore.getAlarmById(alarmId))
        val hardCall = clock.hardAlarms.last()
        val smartCall = clock.smartWindows.last()
        assertEquals(20 * 60_000L, hardCall.triggerTimeMs - smartCall.smartStartMs)

        // Snooze schedules 9m ahead
        manager.scheduleSnooze(alarmId, snoozeMinutes = 9)
        assertTrue(clock.hardAlarms.last().isSnooze)
        assertEquals(now.toInstant().toEpochMilli() + 9 * 60_000L, clock.hardAlarms.last().triggerTimeMs)

        // Clear calls and verify restoreAllOnBoot() restores enabled alarms AND bedtime reminder
        clock.hardAlarms.clear()
        clock.reminders.clear()
        manager.restoreAllOnBoot()
        assertEquals(1, clock.hardAlarms.size)
        assertEquals(1, clock.reminders.size)

        // Disabling bedtime reminder cancels it on sync
        prefsSource.flow.value = prefsSource.flow.value.copy(bedtimeReminderEnabled = false)
        manager.syncBedtimeReminder(today)
        assertFalse(clock.reminderCancelCount == 0)
    }
}
