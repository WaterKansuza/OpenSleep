package org.opensleep.app.service.tracking

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opensleep.app.service.audio.NightSoundClassifier
import org.opensleep.app.service.audio.SoundClassificationResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

@Singleton
class AndroidSensorAudioAdapter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val nightSoundClassifier: NightSoundClassifier
) : PassiveHardwarePort, SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    override val hasAccelerometer: Boolean
        get() = accelerometer != null

    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioJob: Job? = null
    @Volatile
    private var accelCallback: ((Float, Float, Float) -> Unit)? = null

    override fun start(
        soundClassificationEnabled: Boolean,
        onAccelSample: (x: Float, y: Float, z: Float) -> Unit,
        onAudioFrame: (pcm: ShortArray, count: Int, timestampMs: Long) -> Unit
    ) {
        accelCallback = onAccelSample
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }

        if (hasMicPermission()) {
            if (soundClassificationEnabled) {
                nightSoundClassifier.initialize()
            } else {
                nightSoundClassifier.close()
            }
            startAudioLoop(onAudioFrame)
        }
    }

    override fun stop() {
        sensorManager.unregisterListener(this)
        accelCallback = null
        audioJob?.cancel()
        audioJob = null
        nightSoundClassifier.close()
    }

    override fun classifySoundWindow(pcmFloat15600: FloatArray): SoundClassificationResult? =
        nightSoundClassifier.classifyWindow(pcmFloat15600)

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        accelCallback?.invoke(event.values[0], event.values[1], event.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun startAudioLoop(onAudioFrame: (ShortArray, Int, Long) -> Unit) {
        audioJob?.cancel()
        audioJob = audioScope.launch {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) return@launch

            val frameSize = 1024
            val bufferSize = max(minBuffer, frameSize * 4)
            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (_: SecurityException) {
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return@launch
            }

            val pcmBuffer = ShortArray(frameSize)
            try {
                recorder.startRecording()
                while (isActive) {
                    val readCount = recorder.read(pcmBuffer, 0, frameSize)
                    if (readCount > 0) {
                        onAudioFrame(pcmBuffer, readCount, System.currentTimeMillis())
                    }
                }
            } finally {
                runCatching {
                    recorder.stop()
                    recorder.release()
                }
            }
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
    }
}
