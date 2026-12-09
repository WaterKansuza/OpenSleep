package org.opensleep.app.service.tracking

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.SleepStage
import org.opensleep.app.data.local.db.SoundCategory
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.repository.InMemorySleepRecordStore
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesSource
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepDebtEngine
import java.time.LocalDate

private class FakeTrackingClock(
    private val scheduler: TestCoroutineScheduler,
    private val baseMs: Long = 1_700_000_000_000L,
    private val epochDay: Long = LocalDate.now().toEpochDay()
) : TrackingClock {
    override fun nowMs(): Long = baseMs + scheduler.currentTime
    override fun todayEpochDay(): Long = epochDay
    override fun zoneOffsetSeconds(epochMs: Long): Int = 0
    override suspend fun delayMs(ms: Long) = delay(ms)
}

private class FakeSleepSensing(
    override val activeMode: TrackingMode = TrackingMode.SONAR,
    private val readingsQueue: ArrayDeque<EpochReading> = ArrayDeque(),
    private val soundsPerPoll: ArrayDeque<List<DetectedSoundEvent>> = ArrayDeque()
) : SleepSensing {
    override val liveWaveFlow: SharedFlow<Float> = MutableSharedFlow()
    override val gestureSnoozeEvents: SharedFlow<Unit> = MutableSharedFlow()
    var started = false
    var stopped = false

    override suspend fun start() { started = true }
    override suspend fun stop() { stopped = true }

    override fun collectLatestEpochReading(windowStartMs: Long, windowEndMs: Long): EpochReading {
        return if (readingsQueue.isNotEmpty()) {
            readingsQueue.removeFirst()
        } else {
            EpochReading(windowEndMs, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 12.2f)
        }
    }

    override fun drainDetectedSoundEvents(): List<DetectedSoundEvent> {
        return if (soundsPerPoll.isNotEmpty()) soundsPerPoll.removeFirst() else emptyList()
    }

    override suspend fun runHardwareCalibration(): Pair<Boolean, Float> = true to 15f
}

private class FakeAlarmTriggerPort : AlarmTriggerPort {
    val triggered = mutableListOf<Pair<Long, String?>>()
    val cancelled = mutableListOf<Long>()
    override fun triggerAlarm(alarmId: Long, label: String?) { triggered += alarmId to label }
    override fun cancelAlarm(alarmId: Long) { cancelled += alarmId }
}

private class FakeTrackingPrefsSource(
    private val state: UserPreferencesState = UserPreferencesState()
) : UserPreferencesSource {
    override val preferencesFlow: Flow<UserPreferencesState> = MutableStateFlow(state)
    override suspend fun getSnapshot(): UserPreferencesState = state
}

@OptIn(ExperimentalCoroutinesApi::class)
class NightTrackingTest {

    @Test
    fun `stages epochs, prevents AWAKE to DEEP jump, detects DEEP and REM, flushes batches, and smooths spike on finalize`() = runTest {
        val scheduler = testScheduler
        val clock = FakeTrackingClock(scheduler)
        val readings = ArrayDeque<EpochReading>().apply {
            // Epoch 1: AWAKE
            add(EpochReading(0L, motionIntensity = 0.50f, soundEnergyDb = -30f, breathingRateBpm = 16f))
            // Epoch 2: sudden calm -> must enter LIGHT, NOT jump directly to DEEP
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 12f))
            // Epochs 3..9: 7 calm epochs with steady slow breathing -> enters DEEP
            repeat(7) {
                add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 12.1f))
            }
            // Epoch 10: isolated AWAKE spike (motion 0.45 < 0.55) followed by DEEP -> postProcess smooths to LIGHT!
            add(EpochReading(0L, motionIntensity = 0.45f, soundEnergyDb = -40f, breathingRateBpm = 15f))
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 12.0f))
            // Epochs 12..17: 6 calm epochs with variable breathing -> satisfies 6 calm epochs & enters REM
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 18.5f))
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 12.0f))
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 18.8f))
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 12.5f))
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 18.4f))
            add(EpochReading(0L, motionIntensity = 0.01f, soundEnergyDb = -65f, breathingRateBpm = 13.0f))
        }
        val sensing = FakeSleepSensing(
            activeMode = TrackingMode.SONAR,
            readingsQueue = readings,
            soundsPerPoll = ArrayDeque<List<DetectedSoundEvent>>().apply {
                add(listOf(DetectedSoundEvent(clock.nowMs() + 5_000L, 2, SoundCategory.SNORING, 0.8f, -32f)))
            }
        )
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        val trigger = FakeAlarmTriggerPort()
        val controller = NightTrackingController(
            sleepSensing = sensing,
            sleepRecordRepository = repo,
            preferencesSource = FakeTrackingPrefsSource(),
            clock = clock,
            alarmTrigger = trigger,
            ioContext = StandardTestDispatcher(scheduler)
        )

        controller.start(backgroundScope, SessionType.NIGHT, WakeMode.NATURAL_NO_ALARM)
        runCurrent()
        assertTrue(controller.state.value.isTracking)
        assertTrue(sensing.started)

        // Advance 2 epochs (60s): Epoch 2 must be LIGHT, not DEEP
        advanceTimeBy(60_000L)
        runCurrent()
        assertEquals(SleepStage.LIGHT, controller.state.value.currentStage)

        // Advance to Epoch 9 (+210s): prolonged stillness enters DEEP
        advanceTimeBy(210_000L)
        runCurrent()
        assertEquals(SleepStage.DEEP, controller.state.value.currentStage)

        // Advance to Epoch 10 (+30s): reaches 10-epoch batch flush & triggers AWAKE
        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(SleepStage.AWAKE, controller.state.value.currentStage)
        val sid = controller.state.value.activeSessionId!!
        assertEquals(10, repo.getEpochsForSession(sid).size)

        // Advance remaining 7 epochs (+210s) into REM
        advanceTimeBy(210_000L)
        runCurrent()
        assertEquals(SleepStage.REM, controller.state.value.currentStage)

        val finalizedId = controller.stopAndFinalize()
        assertEquals(sid, finalizedId)
        assertTrue(sensing.stopped)
        assertFalse(controller.state.value.isTracking)
        assertEquals(sid, controller.state.value.pendingCheckInSessionId)

        val finalEpochs = repo.getEpochsForSession(sid)
        assertEquals(17, finalEpochs.size)
        // Epoch at index 9 (10th epoch) was isolated AWAKE between DEEP/LIGHT with motion 0.45 (<0.55) -> smoothed to LIGHT
        assertEquals(SleepStage.LIGHT, finalEpochs[9].stage)

        val savedSession = repo.getSessionById(sid)!!
        assertFalse(savedSession.isIncomplete)
        assertTrue(savedSession.sleepDurationMs > 0L)
        assertEquals(1, repo.getSoundEventsForSession(sid).size)
    }

    @Test
    fun `power nap timer rings alarm at duration without ending tracking`() = runTest {
        val clock = FakeTrackingClock(testScheduler)
        val sensing = FakeSleepSensing(activeMode = TrackingMode.PASSIVE)
        val repo = SleepRecordRepository(InMemorySleepRecordStore(), SleepDebtEngine())
        val trigger = FakeAlarmTriggerPort()
        val controller = NightTrackingController(
            sleepSensing = sensing,
            sleepRecordRepository = repo,
            preferencesSource = FakeTrackingPrefsSource(),
            clock = clock,
            alarmTrigger = trigger,
            ioContext = StandardTestDispatcher(testScheduler)
        )

        controller.start(backgroundScope, SessionType.NAP, WakeMode.HARD_ALARM, napDurationMin = 20)
        runCurrent()
        assertTrue(trigger.triggered.isEmpty())

        // Advance 20 minutes -> Power Nap rings, but tracking stays active until user dismisses
        advanceTimeBy(20 * 60_000L)
        runCurrent()
        assertEquals(1, trigger.triggered.size)
        assertEquals(-1L, trigger.triggered.single().first)
        assertTrue(trigger.triggered.single().second!!.contains("20p"))
        assertTrue(controller.state.value.isTracking)

        controller.stopAndFinalize()
        assertFalse(controller.state.value.isTracking)
    }

    @Test
    fun `smart wake ignores early window before 20m and triggers on LIGHT after 20m`() = runTest {
        val clock = FakeTrackingClock(testScheduler)
        val sensing = FakeSleepSensing(
            activeMode = TrackingMode.PASSIVE,
            readingsQueue = ArrayDeque<EpochReading>().apply {
                repeat(45) {
                    add(EpochReading(0L, motionIntensity = 0.15f, soundEnergyDb = -50f, breathingRateBpm = null))
                }
            }
        )
        val repo = SleepRecordRepository(InMemorySleepRecordStore(), SleepDebtEngine())
        val trigger = FakeAlarmTriggerPort()
        val controller = NightTrackingController(
            sleepSensing = sensing,
            sleepRecordRepository = repo,
            preferencesSource = FakeTrackingPrefsSource(),
            clock = clock,
            alarmTrigger = trigger,
            ioContext = StandardTestDispatcher(testScheduler)
        )

        controller.start(backgroundScope, SessionType.NIGHT, WakeMode.HARD_ALARM)
        runCurrent()
        controller.enterSmartWakeWindow(alarmId = 42L)

        // 10 minutes in LIGHT -> must NOT trigger Smart Wake yet
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        assertTrue(trigger.triggered.isEmpty())

        // Advance another 10 minutes (total 20m) -> Smart Wake fires, cancels hard alarm, sets SMART_ALARM mode
        advanceTimeBy(10 * 60_000L)
        runCurrent()
        assertEquals(listOf(42L), trigger.cancelled)
        assertEquals(1, trigger.triggered.size)
        assertEquals(42L, trigger.triggered.single().first)
        assertEquals(WakeMode.SMART_ALARM, controller.state.value.wakeMode)

        val sid = controller.stopAndFinalize()
        assertEquals(WakeMode.SMART_ALARM, repo.getSessionById(sid)?.wakeMode)

        controller.clearPendingCheckIn()
        assertEquals(null, controller.state.value.pendingCheckInSessionId)
    }
}
