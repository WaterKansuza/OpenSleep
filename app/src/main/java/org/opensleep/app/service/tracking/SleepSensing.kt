package org.opensleep.app.service.tracking

import kotlinx.coroutines.flow.SharedFlow
import org.opensleep.app.data.local.db.TrackingMode

interface SleepSensing {
    val activeMode: TrackingMode
    val liveWaveFlow: SharedFlow<Float>
    val gestureSnoozeEvents: SharedFlow<Unit>

    suspend fun start()
    suspend fun stop()
    fun collectLatestEpochReading(windowStartMs: Long, windowEndMs: Long): EpochReading
    fun drainDetectedSoundEvents(): List<DetectedSoundEvent>
    suspend fun runHardwareCalibration(): Pair<Boolean, Float>
}
