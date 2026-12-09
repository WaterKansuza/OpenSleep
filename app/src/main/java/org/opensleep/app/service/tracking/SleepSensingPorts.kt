package org.opensleep.app.service.tracking

import org.opensleep.app.service.audio.SoundClassificationResult

interface PassiveHardwarePort {
    val hasAccelerometer: Boolean
    fun start(
        soundClassificationEnabled: Boolean,
        onAccelSample: (x: Float, y: Float, z: Float) -> Unit,
        onAudioFrame: (pcm: ShortArray, count: Int, timestampMs: Long) -> Unit
    )
    fun stop()
    fun classifySoundWindow(pcmFloat15600: FloatArray): SoundClassificationResult?
}

interface SonarHardwarePort {
    val isNativeLoaded: Boolean
    fun startSonar(carrierFreqHz: Double): Boolean
    fun stopSonar()
    fun pollMetrics(): NativeSonarFrame
}
