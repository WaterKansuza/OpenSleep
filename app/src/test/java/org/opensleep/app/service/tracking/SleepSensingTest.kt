package org.opensleep.app.service.tracking

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opensleep.app.data.local.db.SoundCategory
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.repository.InMemorySleepRecordStore
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.domain.engine.SleepDebtEngine
import org.opensleep.app.service.audio.SoundClassificationResult

private class FakePassiveHardwarePort(
    override val hasAccelerometer: Boolean = true,
    var nextClassification: SoundClassificationResult? = SoundClassificationResult(
        category = SoundCategory.SNORING,
        rawLabel = "Snoring",
        confidence = 0.85f
    )
) : PassiveHardwarePort {
    var started = false
    var stopped = false
    var lastAccelCallback: ((Float, Float, Float) -> Unit)? = null
    var lastAudioCallback: ((ShortArray, Int, Long) -> Unit)? = null
    var classifiedCount = 0

    override fun start(
        soundClassificationEnabled: Boolean,
        onAccelSample: (Float, Float, Float) -> Unit,
        onAudioFrame: (ShortArray, Int, Long) -> Unit
    ) {
        started = true
        lastAccelCallback = onAccelSample
        lastAudioCallback = onAudioFrame
    }

    override fun stop() {
        stopped = true
    }

    override fun classifySoundWindow(pcmFloat15600: FloatArray): SoundClassificationResult? {
        classifiedCount++
        return nextClassification
    }
}

private class FakeSonarHardwarePort(
    override val isNativeLoaded: Boolean = true,
    var startResult: Boolean = true,
    var scriptedFrames: MutableList<NativeSonarFrame> = mutableListOf()
) : SonarHardwarePort {
    var startedFreq: Double? = null
    var stopped = false

    override fun startSonar(carrierFreqHz: Double): Boolean {
        startedFreq = carrierFreqHz
        return startResult
    }

    override fun stopSonar() {
        stopped = true
    }

    override fun pollMetrics(): NativeSonarFrame {
        return if (scriptedFrames.size > 1) {
            scriptedFrames.removeAt(0)
        } else {
            scriptedFrames.firstOrNull() ?: NativeSonarFrame(0f, 0f, 0f, 0f, -99f, 0f)
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SleepSensingTest {

    private fun buildSensing(
        passive: FakePassiveHardwarePort,
        sonar: FakeSonarHardwarePort,
        repo: SleepRecordRepository,
        pollingDispatcher: TestDispatcher,
        sonarExperimentalEnabled: Boolean = true,
        useRealYieldDelay: Boolean = true,
        nowMsRef: () -> Long = { 1_000L }
    ): DefaultSleepSensing {
        return DefaultSleepSensing(
            passiveHardware = passive,
            sonarHardware = sonar,
            sleepRecordRepository = repo,
            isSoundClassificationEnabled = { true },
            isSonarExperimentalEnabled = { sonarExperimentalEnabled },
            nowMsProvider = nowMsRef,
            delayFn = { ms -> if (useRealYieldDelay) delay(ms) },
            ioContext = Dispatchers.Unconfined,
            pollingDispatcher = pollingDispatcher
        )
    }

    @Test
    fun `sonar start failure falls back cleanly to PASSIVE mode and preserves YAMNet sound events`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        repo.updateSonarHardwareSupported(true)

        val passive = FakePassiveHardwarePort()
        val sonar = FakeSonarHardwarePort(isNativeLoaded = true, startResult = false)
        var currentNow = 10_000L
        val sensing = buildSensing(passive, sonar, repo, StandardTestDispatcher(testScheduler)) { currentNow }

        sensing.start()
        assertEquals(TrackingMode.PASSIVE, sensing.activeMode)
        assertTrue(passive.started)

        // Feed 468 quiet frames (~ -40 dB) to finish 75th-percentile noise floor calibration
        val quietPcm = ShortArray(1024) { 300 }
        repeat(DefaultSleepSensing.CALIBRATION_FRAMES_TARGET) { idx ->
            currentNow += 64L
            sensing.onAudioFrame(quietPcm, quietPcm.size, currentNow)
        }

        // Feed a loud transient frame (> +12 dB over floor) with full ring buffer -> triggers YAMNet
        val loudPcm = ShortArray(1024) { 12_000 }
        currentNow += 15_000L
        sensing.onAudioFrame(loudPcm, loudPcm.size, currentNow)

        // Feed another loud frame within 12s cooldown -> must be suppressed
        currentNow += 3_000L
        sensing.onAudioFrame(loudPcm, loudPcm.size, currentNow)

        val events = sensing.drainDetectedSoundEvents()
        assertEquals(1, events.size)
        assertEquals(SoundCategory.SNORING, events.single().category)
        assertEquals(1, passive.classifiedCount)

        sensing.stop()
        assertTrue(passive.stopped)
    }

    @Test
    fun `sonar mode emits breath wave, debounces gesture snooze at 2-5s, and averages epoch metrics`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        repo.updateSonarHardwareSupported(true)

        val passive = FakePassiveHardwarePort()
        val sonar = FakeSonarHardwarePort(isNativeLoaded = true, startResult = true)
        val sensing = buildSensing(passive, sonar, repo, StandardTestDispatcher(testScheduler))

        val waves = mutableListOf<Float>()
        val gestures = mutableListOf<Unit>()
        val wJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            sensing.liveWaveFlow.collect { waves.add(it) }
        }
        val gJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            sensing.gestureSnoozeEvents.collect { gestures.add(it) }
        }

        sensing.processSonarFrame(
            NativeSonarFrame(motionIntensity = 0.2f, breathingBpm = 14f, confidence = 0.9f, gestureImpulse = 2.1f, carrierSnrDb = 18f, latestBreathWave = 0.5f),
            nowMs = 5_000L
        )
        // Inside 2.5s debounce -> wave emitted, gesture ignored
        sensing.processSonarFrame(
            NativeSonarFrame(motionIntensity = 0.4f, breathingBpm = 16f, confidence = 0.8f, gestureImpulse = 2.4f, carrierSnrDb = 18f, latestBreathWave = -0.3f),
            nowMs = 6_000L
        )
        // After 2.5s debounce -> gesture emitted again
        sensing.processSonarFrame(
            NativeSonarFrame(motionIntensity = 0.3f, breathingBpm = 15f, confidence = 0.85f, gestureImpulse = 2.0f, carrierSnrDb = 18f, latestBreathWave = 0.1f),
            nowMs = 8_000L
        )

        assertEquals(listOf(0.5f, -0.3f, 0.1f), waves)
        assertEquals(2, gestures.size)

        // Force activeMode to SONAR by starting and immediately reading
        sonar.scriptedFrames.add(NativeSonarFrame(0.3f, 15f, 0.9f, 0f, 18f, 0.2f))
        sensing.start()
        assertEquals(TrackingMode.SONAR, sensing.activeMode)
        sensing.processSonarFrame(NativeSonarFrame(0.2f, 14f, 0.8f, 0f, 18f, 0.2f), nowMs = 9_000L)
        val reading = sensing.collectLatestEpochReading(0L, 30_000L)
        assertEquals(14f, reading.breathingRateBpm)
        assertTrue(reading.motionIntensity > 0f)

        sensing.stop()
        assertTrue(sonar.stopped)
        wJob.cancel()
        gJob.cancel()
    }

    @Test
    fun `hardware calibration persists sonarHardwareSupported based on 10 dB SNR threshold`() = runTest {
        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        val passive = FakePassiveHardwarePort()
        val sonar = FakeSonarHardwarePort(
            isNativeLoaded = true,
            startResult = true,
            scriptedFrames = mutableListOf(
                NativeSonarFrame(0f, 0f, 0f, 0f, carrierSnrDb = 6.5f, 0f),
                NativeSonarFrame(0f, 0f, 0f, 0f, carrierSnrDb = 12.4f, 0f)
            )
        )
        val sensing = buildSensing(
            passive,
            sonar,
            repo,
            StandardTestDispatcher(testScheduler),
            useRealYieldDelay = false
        )

        val (supported, snr) = sensing.runHardwareCalibration()
        assertTrue(supported)
        assertEquals(12.4f, snr)
        assertEquals(true, repo.getProfile().sonarHardwareSupported)
        assertTrue(sonar.stopped)

        // Low SNR fails threshold
        sonar.scriptedFrames = mutableListOf(NativeSonarFrame(0f, 0f, 0f, 0f, carrierSnrDb = 5.0f, 0f))
        val (supportedLow, snrLow) = sensing.runHardwareCalibration()
        assertFalse(supportedLow)
        assertEquals(5.0f, snrLow)
        assertEquals(false, repo.getProfile().sonarHardwareSupported)
    }
}
