package org.opensleep.app.service.tracking

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opensleep.app.data.local.db.SoundCategory
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.service.audio.NightSoundClassifier
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Deep SleepSensing module: owns Sonar/Passive mode selection, single-point fallback,
 * 3-axis gravity filtering, 75th-percentile noise-floor calibration, ring-buffer DSP,
 * YAMNet gating, breath waveform & gesture debounce, and hardware calibration.
 */
@Singleton
class DefaultSleepSensing(
    private val passiveHardware: PassiveHardwarePort,
    private val sonarHardware: SonarHardwarePort,
    private val sleepRecordRepository: SleepRecordRepository,
    private val isSoundClassificationEnabled: suspend () -> Boolean,
    private val isSonarExperimentalEnabled: suspend () -> Boolean = { false },
    private val nowMsProvider: () -> Long = System::currentTimeMillis,
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val ioContext: CoroutineContext = Dispatchers.IO,
    private val pollingDispatcher: CoroutineContext = Dispatchers.Default
) : SleepSensing {

    @Inject
    constructor(
        passiveHardware: PassiveHardwarePort,
        sonarHardware: SonarHardwarePort,
        sleepRecordRepository: SleepRecordRepository,
        userPreferencesRepository: UserPreferencesRepository
    ) : this(
        passiveHardware = passiveHardware,
        sonarHardware = sonarHardware,
        sleepRecordRepository = sleepRecordRepository,
        isSoundClassificationEnabled = { userPreferencesRepository.getSnapshot().soundClassificationEnabled },
        isSonarExperimentalEnabled = { userPreferencesRepository.getSnapshot().sonarExperimentalEnabled },
        nowMsProvider = System::currentTimeMillis,
        delayFn = { ms -> delay(ms) },
        ioContext = Dispatchers.IO,
        pollingDispatcher = Dispatchers.Default
    )

    private val scope = CoroutineScope(SupervisorJob() + pollingDispatcher)
    private var pollJob: Job? = null

    private val _liveWaveFlow = MutableSharedFlow<Float>(extraBufferCapacity = 64)
    override val liveWaveFlow: SharedFlow<Float> = _liveWaveFlow.asSharedFlow()

    private val _gestureSnoozeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    override val gestureSnoozeEvents: SharedFlow<Unit> = _gestureSnoozeEvents.asSharedFlow()

    @Volatile
    private var _activeMode: TrackingMode = TrackingMode.PASSIVE
    override val activeMode: TrackingMode
        get() = _activeMode

    private val lock = Any()

    // Passive DSP accumulators
    private val gravity = FloatArray(3)
    private var isGravityInitialized = false
    private var motionSum = 0.0
    private var motionPeak = 0f
    private var motionSampleCount = 0
    private var soundEnergyPeakDb = -90f
    private var soundActiveFrames = 0
    private var soundTotalFrames = 0

    private val calibrationSamplesDb = mutableListOf<Float>()
    private var isNoiseCalibrated = false
    private var adaptiveNoiseFloorDb = -48f

    private var yamnetEnabledForSession = true
    private val audioRing15600 = FloatArray(NightSoundClassifier.REQUIRED_SAMPLES_16KHZ)
    private var ringWritePos = 0
    private var ringSampleCount = 0
    private var lastSoundClassifiedMs = 0L
    private val detectedEvents = mutableListOf<DetectedSoundEvent>()
    private val classifyInFlight = AtomicBoolean(false)

    // Sonar accumulators
    private var sonarMotionSum = 0.0
    private var sonarMotionCount = 0
    private var sonarConfidenceSum = 0.0
    private var lastValidBpm = 0f
    private var lastGestureAtMs = 0L

    override suspend fun start() {
        resetAllState()
        val profile = sleepRecordRepository.getProfile()
        yamnetEnabledForSession = isSoundClassificationEnabled()
        val sonarOptIn = isSonarExperimentalEnabled()

        val canTrySonar = sonarOptIn && profile.sonarHardwareSupported == true && sonarHardware.isNativeLoaded
        if (canTrySonar && sonarHardware.startSonar(CARRIER_FREQ_HZ)) {
            _activeMode = TrackingMode.SONAR
            startSonarPollingLoop()
            return
        }

        // Single-point fallback to Passive mode (updates activeMode and keeps YAMNet events working)
        _activeMode = TrackingMode.PASSIVE
        withContext(ioContext) {
            passiveHardware.start(
                soundClassificationEnabled = yamnetEnabledForSession,
                onAccelSample = ::onAccelSample,
                onAudioFrame = ::onAudioFrame
            )
        }
    }

    override suspend fun stop() {
        pollJob?.cancel()
        pollJob = null
        if (_activeMode == TrackingMode.SONAR) {
            sonarHardware.stopSonar()
        } else {
            withContext(ioContext) {
                passiveHardware.stop()
            }
        }
        _activeMode = TrackingMode.PASSIVE
    }

    override fun collectLatestEpochReading(windowStartMs: Long, windowEndMs: Long): EpochReading {
        return if (_activeMode == TrackingMode.SONAR) {
            collectSonarEpochReading(windowEndMs)
        } else {
            collectPassiveEpochReading(windowEndMs)
        }
    }

    override fun drainDetectedSoundEvents(): List<DetectedSoundEvent> {
        synchronized(lock) {
            if (detectedEvents.isEmpty()) return emptyList()
            val copy = detectedEvents.toList()
            detectedEvents.clear()
            return copy
        }
    }

    override suspend fun runHardwareCalibration(): Pair<Boolean, Float> {
        if (!sonarHardware.isNativeLoaded || !sonarHardware.startSonar(CARRIER_FREQ_HZ)) {
            sleepRecordRepository.updateSonarHardwareSupported(false)
            return false to -99f
        }
        return try {
            var maxSnr = -99f
            repeat(10) {
                delayFn(CALIBRATION_POLL_INTERVAL_MS)
                val frame = sonarHardware.pollMetrics()
                if (frame.carrierSnrDb > maxSnr) maxSnr = frame.carrierSnrDb
            }
            val supported = maxSnr >= CALIBRATION_MIN_SNR_DB
            sleepRecordRepository.updateSonarHardwareSupported(supported)
            supported to maxSnr
        } finally {
            sonarHardware.stopSonar()
        }
    }

    private fun startSonarPollingLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                delayFn(SONAR_POLL_INTERVAL_MS)
                val frame = sonarHardware.pollMetrics()
                processSonarFrame(frame, nowMsProvider())
            }
        }
    }

    internal fun processSonarFrame(frame: NativeSonarFrame, nowMs: Long) {
        _liveWaveFlow.tryEmit(frame.latestBreathWave)
        if (frame.gestureImpulse > GESTURE_IMPULSE_THRESHOLD &&
            nowMs - lastGestureAtMs > GESTURE_DEBOUNCE_MS
        ) {
            lastGestureAtMs = nowMs
            _gestureSnoozeEvents.tryEmit(Unit)
        }
        synchronized(lock) {
            sonarMotionSum += frame.motionIntensity
            sonarConfidenceSum += frame.confidence
            sonarMotionCount++
            if (frame.breathingBpm in 6.0f..30.0f) {
                lastValidBpm = frame.breathingBpm
            }
        }
    }

    private fun onAccelSample(x: Float, y: Float, z: Float) {
        if (!isGravityInitialized) {
            gravity[0] = x
            gravity[1] = y
            gravity[2] = z
            isGravityInitialized = true
            return
        }
        gravity[0] = GRAVITY_ALPHA * gravity[0] + (1f - GRAVITY_ALPHA) * x
        gravity[1] = GRAVITY_ALPHA * gravity[1] + (1f - GRAVITY_ALPHA) * y
        gravity[2] = GRAVITY_ALPHA * gravity[2] + (1f - GRAVITY_ALPHA) * z

        val lx = x - gravity[0]
        val ly = y - gravity[1]
        val lz = z - gravity[2]
        val linearMagnitude = sqrt(lx * lx + ly * ly + lz * lz)
        val cleanMotion = if (linearMagnitude < 0.03f) 0f else linearMagnitude

        synchronized(lock) {
            motionSum += cleanMotion
            if (cleanMotion > motionPeak) motionPeak = cleanMotion
            motionSampleCount++
        }
    }

    internal fun onAudioFrame(pcmBuffer: ShortArray, readCount: Int, nowMs: Long) {
        if (readCount <= 0) return
        if (yamnetEnabledForSession) {
            appendSamplesToRing(pcmBuffer, readCount)
        }
        val db = computeRmsDb(pcmBuffer, readCount)
        var snapshotToClassify: FloatArray? = null

        synchronized(lock) {
            if (!isNoiseCalibrated) {
                calibrationSamplesDb.add(db)
                if (calibrationSamplesDb.size >= CALIBRATION_FRAMES_TARGET) {
                    val sorted = calibrationSamplesDb.sorted()
                    val p75Idx = ((sorted.size - 1) * 0.75f).toInt()
                    adaptiveNoiseFloorDb = sorted[p75Idx]
                    isNoiseCalibrated = true
                    calibrationSamplesDb.clear()
                }
            } else {
                if (db <= adaptiveNoiseFloorDb + 8f) {
                    val alpha = if (db < adaptiveNoiseFloorDb) 0.08f else 0.03f
                    adaptiveNoiseFloorDb = (1f - alpha) * adaptiveNoiseFloorDb + alpha * db
                }
                if (db > adaptiveNoiseFloorDb + SOUND_TRANSIENT_MARGIN_DB) {
                    soundActiveFrames++
                    if (yamnetEnabledForSession &&
                        ringSampleCount >= NightSoundClassifier.REQUIRED_SAMPLES_16KHZ &&
                        nowMs - lastSoundClassifiedMs >= SOUND_CLASSIFY_COOLDOWN_MS
                    ) {
                        lastSoundClassifiedMs = nowMs
                        snapshotToClassify = snapshotOrderedRing()
                    }
                }
            }
            if (db > soundEnergyPeakDb) soundEnergyPeakDb = db
            soundTotalFrames++
        }

        snapshotToClassify?.let { window ->
            if (classifyInFlight.compareAndSet(false, true)) {
                scope.launch(ioContext) {
                    try {
                        val result = passiveHardware.classifySoundWindow(window)
                        if (result != null && result.category != SoundCategory.UNKNOWN) {
                            synchronized(lock) {
                                detectedEvents.add(
                                    DetectedSoundEvent(
                                        timestampMs = nowMs,
                                        durationSeconds = 2,
                                        category = result.category,
                                        confidence = result.confidence,
                                        decibelPeak = db
                                    )
                                )
                            }
                        }
                    } finally {
                        classifyInFlight.set(false)
                    }
                }
            }
        }
    }

    private fun collectSonarEpochReading(windowEndMs: Long): EpochReading {
        val avgMotion: Float
        val avgConf: Float
        val bpm: Float?
        synchronized(lock) {
            avgMotion = if (sonarMotionCount > 0) (sonarMotionSum / sonarMotionCount).toFloat() else 0f
            avgConf = if (sonarMotionCount > 0) (sonarConfidenceSum / sonarMotionCount).toFloat() else 0.5f
            bpm = if (lastValidBpm > 0f) lastValidBpm else null
            sonarMotionSum = 0.0
            sonarConfidenceSum = 0.0
            sonarMotionCount = 0
        }
        return EpochReading(
            timestampMs = windowEndMs,
            motionIntensity = max(0f, avgMotion),
            soundEnergyDb = -60f,
            breathingRateBpm = bpm,
            confidence = avgConf
        )
    }

    private fun collectPassiveEpochReading(windowEndMs: Long): EpochReading {
        val avgMotion: Float
        val peakMotion: Float
        val peakDb: Float
        val soundActiveRatio: Float
        val calibrated: Boolean
        synchronized(lock) {
            avgMotion = if (motionSampleCount > 0) (motionSum / motionSampleCount).toFloat() else 0f
            peakMotion = motionPeak
            peakDb = soundEnergyPeakDb
            calibrated = isNoiseCalibrated
            soundActiveRatio = if (calibrated && soundTotalFrames > 0) {
                soundActiveFrames.toFloat() / soundTotalFrames.toFloat()
            } else 0f
            resetPassiveWindowAccumulatorsLocked()
        }

        val accelScore = (avgMotion * 0.6f + peakMotion * 0.4f) / MOTION_SCALE
        val soundContribution = (soundActiveRatio * 0.35f).coerceIn(0f, MAX_SOUND_CONTRIBUTION)
        val combinedMotion = (accelScore + soundContribution).coerceIn(0f, 1.5f)

        return EpochReading(
            timestampMs = windowEndMs,
            motionIntensity = combinedMotion,
            soundEnergyDb = peakDb,
            breathingRateBpm = null,
            confidence = if (passiveHardware.hasAccelerometer) 0.88f else 0.70f
        )
    }

    private fun resetAllState() {
        synchronized(lock) {
            resetPassiveWindowAccumulatorsLocked()
            calibrationSamplesDb.clear()
            isNoiseCalibrated = false
            adaptiveNoiseFloorDb = -48f
            ringWritePos = 0
            ringSampleCount = 0
            lastSoundClassifiedMs = 0L
            detectedEvents.clear()
            sonarMotionSum = 0.0
            sonarMotionCount = 0
            sonarConfidenceSum = 0.0
            lastValidBpm = 0f
            lastGestureAtMs = 0L
        }
        isGravityInitialized = false
    }

    private fun resetPassiveWindowAccumulatorsLocked() {
        motionSum = 0.0
        motionPeak = 0f
        motionSampleCount = 0
        soundEnergyPeakDb = -90f
        soundActiveFrames = 0
        soundTotalFrames = 0
    }

    private fun appendSamplesToRing(pcm: ShortArray, count: Int) {
        val len = audioRing15600.size
        for (i in 0 until count) {
            audioRing15600[ringWritePos] = pcm[i] / 32768.0f
            ringWritePos = (ringWritePos + 1) % len
            if (ringSampleCount < len) ringSampleCount++
        }
    }

    private fun snapshotOrderedRing(): FloatArray {
        val len = audioRing15600.size
        val out = FloatArray(len)
        val firstChunk = len - ringWritePos
        System.arraycopy(audioRing15600, ringWritePos, out, 0, firstChunk)
        if (ringWritePos > 0) {
            System.arraycopy(audioRing15600, 0, out, firstChunk, ringWritePos)
        }
        return out
    }

    private fun computeRmsDb(samples: ShortArray, count: Int): Float {
        var sumSquares = 0.0
        for (i in 0 until count) {
            val norm = samples[i] / 32768.0
            sumSquares += norm * norm
        }
        val rms = sqrt(sumSquares / count).coerceAtLeast(1e-6)
        return (20.0 * log10(rms)).toFloat()
    }

    companion object {
        const val CARRIER_FREQ_HZ = 18750.0
        const val CALIBRATION_MIN_SNR_DB = 10.0f
        const val CALIBRATION_FRAMES_TARGET = 468
        const val SOUND_CLASSIFY_COOLDOWN_MS = 12_000L
        const val GESTURE_DEBOUNCE_MS = 2_500L
        private const val GRAVITY_ALPHA = 0.85f
        private const val MOTION_SCALE = 1.8f
        private const val SOUND_TRANSIENT_MARGIN_DB = 12f
        private const val MAX_SOUND_CONTRIBUTION = 0.15f
        private const val GESTURE_IMPULSE_THRESHOLD = 1.8f
        private const val SONAR_POLL_INTERVAL_MS = 200L
        private const val CALIBRATION_POLL_INTERVAL_MS = 250L
    }
}
