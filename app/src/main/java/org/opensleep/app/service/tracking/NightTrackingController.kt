package org.opensleep.app.service.tracking

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.SleepStage
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesSource
import java.time.Instant
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlin.math.sqrt

/**
 * Deep NightTracking module: owns active tracking state, 30s epoch loop,
 * real-time staging and post-processing, batch flushing, Power Nap countdown,
 * Smart Wake Window gating, and session finalization.
 */
@Singleton
class NightTrackingController(
    private val sleepSensing: SleepSensing,
    private val sleepRecordRepository: SleepRecordRepository,
    private val preferencesSource: UserPreferencesSource,
    private val clock: TrackingClock,
    private val alarmTrigger: AlarmTriggerPort,
    private val ioContext: CoroutineContext = Dispatchers.IO
) {
    @Inject
    constructor(
        sleepSensing: SleepSensing,
        sleepRecordRepository: SleepRecordRepository,
        preferencesSource: UserPreferencesSource,
        clock: TrackingClock,
        alarmTrigger: AlarmTriggerPort
    ) : this(
        sleepSensing = sleepSensing,
        sleepRecordRepository = sleepRecordRepository,
        preferencesSource = preferencesSource,
        clock = clock,
        alarmTrigger = alarmTrigger,
        ioContext = Dispatchers.IO
    )

    private val _state = MutableStateFlow(TrackingUiState())
    val state: StateFlow<TrackingUiState> = _state.asStateFlow()

    private var trackingJob: Job? = null
    private var activeSessionId: Long = -1L
    private var smartWakeTriggered = false
    private val epochBuffer = mutableListOf<SleepEpochEntity>()
    private val recentEpochs = ArrayDeque<SleepEpochEntity>(10)
    private val soundEventBuffer = mutableListOf<SoundEventEntity>()
    private var totalEpochCount = 0
    private var sessionStartMs: Long = 0L

    val isRunning: Boolean
        get() = trackingJob?.isActive == true

    fun start(
        scope: CoroutineScope,
        sessionType: SessionType,
        wakeMode: WakeMode,
        napDurationMin: Int = -1
    ) {
        if (trackingJob?.isActive == true) return
        smartWakeTriggered = false
        recentEpochs.clear()
        epochBuffer.clear()
        soundEventBuffer.clear()
        totalEpochCount = 0

        trackingJob = scope.launch {
            val nowMs = clock.nowMs()
            sessionStartMs = nowMs
            val zoneOffsetSec = clock.zoneOffsetSeconds(nowMs)

            sleepSensing.start()

            val initialSession = SleepSessionEntity(
                referenceDateEpochDay = clock.todayEpochDay(),
                sessionType = sessionType,
                trackingMode = sleepSensing.activeMode,
                wakeMode = wakeMode,
                startTimeMs = nowMs,
                endTimeMs = nowMs,
                asleepTimeMs = nowMs,
                wakeUpTimeMs = nowMs,
                zoneOffsetSeconds = zoneOffsetSec,
                isIncomplete = true
            )
            activeSessionId = withContext(ioContext) {
                sleepRecordRepository.insertInitialSession(initialSession)
            }

            _state.value = _state.value.copy(
                isTracking = true,
                activeSessionId = activeSessionId,
                startTimeMs = nowMs,
                trackingMode = sleepSensing.activeMode,
                wakeMode = wakeMode,
                currentStage = SleepStage.AWAKE,
                isInSmartWakeWindow = false
            )

            // Khi hết giờ Power Nap: Kích hoạt chuông báo thức nhưng KHÔNG tự động kết thúc phiên đo!
            if (sessionType == SessionType.NAP && napDurationMin > 0) {
                launch {
                    clock.delayMs(napDurationMin * 60_000L)
                    if (isActive) {
                        alarmTrigger.triggerAlarm(
                            alarmId = -1L,
                            label = "Hết giờ chợp mắt (Power Nap ${napDurationMin}p)"
                        )
                    }
                }
            }

            var windowStart = clock.nowMs()
            while (isActive) {
                clock.delayMs(EPOCH_INTERVAL_MS)
                val windowEnd = clock.nowMs()
                val reading = sleepSensing.collectLatestEpochReading(windowStart, windowEnd)
                windowStart = windowEnd

                totalEpochCount++
                val stage = classifyRealtimeEpoch(
                    current = reading,
                    recentHistory = recentEpochs.toList(),
                    totalElapsedEpochs = totalEpochCount
                )
                val epoch = SleepEpochEntity(
                    sessionId = activeSessionId,
                    timestampMs = windowEnd,
                    stage = stage,
                    motionIntensity = reading.motionIntensity,
                    breathingRateBpm = reading.breathingRateBpm,
                    confidence = reading.confidence
                )
                epochBuffer.add(epoch)

                drainSoundsIntoBuffer(activeSessionId)

                if (recentEpochs.size >= 10) {
                    recentEpochs.removeFirst()
                }
                recentEpochs.addLast(epoch)

                if (epochBuffer.size >= 10 || soundEventBuffer.size >= 5) {
                    flushEpochBuffer()
                }

                _state.value = _state.value.copy(
                    currentStage = stage,
                    latestMotionIntensity = reading.motionIntensity,
                    latestBreathingBpm = reading.breathingRateBpm
                )

                checkSmartWakeTrigger(stage)
            }
        }
    }

    fun setActiveAlarmId(alarmId: Long?) {
        _state.value = _state.value.copy(activeAlarmId = alarmId)
    }

    fun enterSmartWakeWindow(alarmId: Long) {
        _state.value = _state.value.copy(isInSmartWakeWindow = true, activeAlarmId = alarmId)
    }

    fun clearPendingCheckIn() {
        _state.value = _state.value.copy(pendingCheckInSessionId = null)
    }

    suspend fun stopAndFinalize(): Long {
        trackingJob?.cancel()
        trackingJob = null
        sleepSensing.stop()

        val sessionId = activeSessionId
        activeSessionId = -1L

        drainSoundsIntoBuffer(sessionId)
        flushEpochBuffer()

        if (sessionId != -1L) {
            withContext(ioContext) {
                val session = sleepRecordRepository.getSessionById(sessionId)
                val rawEpochs = sleepRecordRepository.getEpochsForSession(sessionId)
                if (session != null) {
                    val endMs = clock.nowMs()
                    val epochs = postProcessNightEpochs(rawEpochs)

                    val lightMs = epochs.count { it.stage == SleepStage.LIGHT } * EPOCH_INTERVAL_MS
                    val deepMs = epochs.count { it.stage == SleepStage.DEEP } * EPOCH_INTERVAL_MS
                    val remMs = epochs.count { it.stage == SleepStage.REM } * EPOCH_INTERVAL_MS
                    val awakeMs = epochs.count { it.stage == SleepStage.AWAKE } * EPOCH_INTERVAL_MS
                    val totalSleepMs = lightMs + deepMs + remMs
                    val microAwakenings = countMicroAwakenings(epochs)

                    val firstAsleep = epochs.firstOrNull { it.stage != SleepStage.AWAKE }?.timestampMs
                        ?: session.startTimeMs
                    val lastWake = epochs.lastOrNull { it.stage != SleepStage.AWAKE }?.timestampMs
                        ?: endMs
                    val refDay = Instant.ofEpochMilli(lastWake)
                        .atOffset(ZoneOffset.ofTotalSeconds(session.zoneOffsetSeconds))
                        .toLocalDate()
                        .toEpochDay()

                    val finalWakeMode = _state.value.wakeMode
                    val draftSession = session.copy(
                        referenceDateEpochDay = refDay,
                        wakeMode = finalWakeMode,
                        endTimeMs = endMs,
                        asleepTimeMs = firstAsleep,
                        wakeUpTimeMs = lastWake,
                        awakeDurationMs = awakeMs,
                        sleepDurationMs = totalSleepMs,
                        lightSleepMs = lightMs,
                        deepSleepMs = deepMs,
                        remSleepMs = remMs,
                        microAwakeningsCount = microAwakenings,
                        isIncomplete = false
                    )
                    val retentionDays = preferencesSource.getSnapshot().soundRetentionDays
                    sleepRecordRepository.completeTrackedSession(
                        completedSession = draftSession,
                        postProcessedEpochs = epochs,
                        soundRetentionDays = retentionDays,
                        todayEpochDay = refDay
                    )
                }
            }
        }

        _state.value = TrackingUiState(pendingCheckInSessionId = sessionId.takeIf { it != -1L })
        recentEpochs.clear()
        return sessionId
    }

    private fun drainSoundsIntoBuffer(sessionId: Long) {
        if (sessionId == -1L) return
        val sounds = sleepSensing.drainDetectedSoundEvents()
        sounds.forEach { ev ->
            soundEventBuffer.add(
                SoundEventEntity(
                    sessionId = sessionId,
                    offsetSeconds = ((ev.timestampMs - sessionStartMs) / 1000L).toInt().coerceAtLeast(0),
                    durationSeconds = ev.durationSeconds,
                    category = ev.category,
                    confidence = ev.confidence,
                    decibelPeak = ev.decibelPeak
                )
            )
        }
    }

    private fun checkSmartWakeTrigger(currentStage: SleepStage) {
        if (smartWakeTriggered) return
        val uiState = _state.value
        if (!uiState.isInSmartWakeWindow) return

        val elapsedMin = (clock.nowMs() - uiState.startTimeMs) / 60_000L
        if (elapsedMin >= 20 && (currentStage == SleepStage.LIGHT || currentStage == SleepStage.AWAKE)) {
            smartWakeTriggered = true
            _state.value = uiState.copy(wakeMode = WakeMode.SMART_ALARM)
            val alarmId = uiState.activeAlarmId ?: -1L
            alarmTrigger.cancelAlarm(alarmId)
            alarmTrigger.triggerAlarm(alarmId)
        }
    }

    private suspend fun flushEpochBuffer() {
        val epochsCopy = if (epochBuffer.isNotEmpty()) epochBuffer.toList().also { epochBuffer.clear() } else emptyList()
        val soundsCopy = if (soundEventBuffer.isNotEmpty()) soundEventBuffer.toList().also { soundEventBuffer.clear() } else emptyList()
        if (epochsCopy.isEmpty() && soundsCopy.isEmpty()) return
        withContext(ioContext) {
            sleepRecordRepository.appendTrackingBatch(epochsCopy, soundsCopy)
        }
    }

    private fun classifyRealtimeEpoch(
        current: EpochReading,
        recentHistory: List<SleepEpochEntity>,
        totalElapsedEpochs: Int
    ): SleepStage {
        val window = recentHistory.takeLast(5).map { it.motionIntensity } + current.motionIntensity
        val weightedMotion = computeWeightedWindowMotion(window)
        val lastStage = recentHistory.lastOrNull()?.stage

        val awakeThreshold = if (lastStage == SleepStage.AWAKE) AWAKE_WEIGHTED_STAY else AWAKE_WEIGHTED_ENTER
        if (current.motionIntensity >= AWAKE_INSTANT_THRESHOLD || weightedMotion >= awakeThreshold) {
            return SleepStage.AWAKE
        }
        if (weightedMotion >= LIGHT_MOTION_THRESHOLD) {
            return SleepStage.LIGHT
        }

        val recentCalmCount = recentHistory.takeLast(DEEP_STILLNESS_EPOCHS_REQUIRED)
            .count { it.motionIntensity < LIGHT_MOTION_THRESHOLD }

        if (lastStage == null || lastStage == SleepStage.AWAKE || recentCalmCount < DEEP_STILLNESS_EPOCHS_REQUIRED) {
            return SleepStage.LIGHT
        }

        val recentBreaths = recentHistory.takeLast(5).mapNotNull { it.breathingRateBpm } +
            listOfNotNull(current.breathingRateBpm)
        if (recentBreaths.size >= 4) {
            val meanBpm = recentBreaths.average().toFloat()
            val stdBpm = computeStdDev(recentBreaths, meanBpm)
            if (stdBpm > 1.25f || meanBpm > 16.2f) return SleepStage.REM
            if (meanBpm in 9.0f..15.8f && stdBpm <= 1.05f) return SleepStage.DEEP
            return SleepStage.LIGHT
        }

        val cyclePos = (totalElapsedEpochs % 180) / 180f
        if (totalElapsedEpochs >= 130 && cyclePos in 0.70f..0.92f && weightedMotion in 0.025f..0.085f) {
            return SleepStage.REM
        }

        return if (weightedMotion < 0.04f && recentCalmCount >= DEEP_STILLNESS_EPOCHS_REQUIRED) {
            SleepStage.DEEP
        } else {
            SleepStage.LIGHT
        }
    }

    private fun postProcessNightEpochs(rawEpochs: List<SleepEpochEntity>): List<SleepEpochEntity> {
        if (rawEpochs.size < 6) return rawEpochs
        val result = rawEpochs.toMutableList()

        for (i in 0 until minOf(6, result.size)) {
            if (result[i].stage == SleepStage.DEEP || result[i].stage == SleepStage.REM) {
                result[i] = result[i].copy(stage = SleepStage.LIGHT)
            }
        }

        for (i in 1 until result.size - 1) {
            val prev = result[i - 1].stage
            val curr = result[i].stage
            val next = result[i + 1].stage
            if (curr == SleepStage.AWAKE && prev != SleepStage.AWAKE && next != SleepStage.AWAKE) {
                if (result[i].motionIntensity < 0.55f) {
                    result[i] = result[i].copy(stage = SleepStage.LIGHT)
                }
            }
        }

        for (i in 1 until result.size - 1) {
            val prev = result[i - 1].stage
            val curr = result[i].stage
            val next = result[i + 1].stage
            if (curr == SleepStage.DEEP && prev != SleepStage.DEEP && next != SleepStage.DEEP) {
                result[i] = result[i].copy(stage = SleepStage.LIGHT)
            }
        }
        return result
    }

    private fun countMicroAwakenings(epochs: List<SleepEpochEntity>): Int {
        var count = 0
        for (i in 1 until epochs.size) {
            if (epochs[i - 1].stage != SleepStage.AWAKE && epochs[i].stage == SleepStage.AWAKE) {
                count++
            }
        }
        return count
    }

    private fun computeWeightedWindowMotion(window: List<Float>): Float {
        if (window.isEmpty()) return 0f
        var weightedSum = 0f
        var weightTotal = 0f
        window.forEachIndexed { idx, value ->
            val w = (idx + 1).toFloat()
            weightedSum += value * w
            weightTotal += w
        }
        return weightedSum / weightTotal
    }

    private fun computeStdDev(values: List<Float>, mean: Float): Float {
        if (values.size < 2) return 0f
        var varianceSum = 0.0
        for (v in values) {
            val diff = v - mean
            varianceSum += diff * diff
        }
        return sqrt(varianceSum / values.size).toFloat()
    }

    companion object {
        const val EPOCH_INTERVAL_MS = 30_000L
        private const val AWAKE_INSTANT_THRESHOLD = 0.42f
        private const val AWAKE_WEIGHTED_ENTER = 0.34f
        private const val AWAKE_WEIGHTED_STAY = 0.24f
        private const val LIGHT_MOTION_THRESHOLD = 0.09f
        private const val DEEP_STILLNESS_EPOCHS_REQUIRED = 6
    }
}
