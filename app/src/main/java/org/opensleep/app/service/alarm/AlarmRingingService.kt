package org.opensleep.app.service.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.service.tracking.NightTimeService
import org.opensleep.app.service.tracking.NightTrackingController
import org.opensleep.app.service.tracking.SleepSensing
import org.opensleep.app.ui.alarm.AlarmRingingActivity
import javax.inject.Inject

@AndroidEntryPoint
class AlarmRingingService : Service() {

    @Inject lateinit var sleepScheduleManager: SleepScheduleManager
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var sleepSensing: SleepSensing
    @Inject lateinit var nightTrackingController: NightTrackingController
    @Inject lateinit var alarmRingingState: AlarmRingingState

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var fadeJob: Job? = null
    private var gestureJob: Job? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var currentAlarmId: Long = -1L
    private var currentAlarmLabel: String? = null

    companion object {
        private const val TAG = "AlarmRingingService"
        const val ACTION_START_RINGING = "org.opensleep.app.ACTION_START_RINGING"
        const val ACTION_SNOOZE = "org.opensleep.app.ACTION_SNOOZE"
        const val ACTION_DISMISS = "org.opensleep.app.ACTION_DISMISS"
        const val EXTRA_ALARM_LABEL = "extra_alarm_label"
        private const val LEGACY_CHANNEL_ID = "opensleep_alarm_channel"
        private const val CHANNEL_ID = "opensleep_alarm_channel_v2"
        private const val NOTIFICATION_ID = 2002
        private const val RING_WAKELOCK_TIMEOUT_MS = 10 * 60 * 1000L

        internal fun resolveFadeSeconds(configFadeSeconds: Int?): Int =
            (configFadeSeconds ?: 12).coerceIn(5, 120)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RINGING -> {
                currentAlarmId = intent.getLongExtra(AlarmContract.EXTRA_ALARM_ID, -1L)
                currentAlarmLabel = intent.getStringExtra(EXTRA_ALARM_LABEL)
                acquireWakeLock()
                startForegroundAlarm()
                scope.launch { startPlaybackAndVibration(currentAlarmId) }
            }
            ACTION_SNOOZE -> {
                val alarmId = intent.getLongExtra(AlarmContract.EXTRA_ALARM_ID, currentAlarmId)
                if (alarmId != -1L) {
                    sleepScheduleManager.scheduleSnooze(alarmId, snoozeMinutes = 9)
                }
                stopSelfGracefully()
            }
            ACTION_DISMISS -> {
                if (nightTrackingController.state.value.isTracking) {
                    val stopTracking = Intent(this, NightTimeService::class.java).apply {
                        action = NightTimeService.ACTION_STOP_TRACKING
                    }
                    runCatching { startService(stopTracking) }
                        .onFailure { Log.w(TAG, "Failed to stop NightTimeService on alarm dismiss", it) }
                }
                stopSelfGracefully()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundAlarm() {
        createNotificationChannel()
        val canSnooze = currentAlarmId != -1L
        val title = currentAlarmLabel ?: "Đã đến giờ thức dậy"
        val fullScreenIntent = Intent(this, AlarmRingingActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
            )
            putExtra(AlarmContract.EXTRA_ALARM_ID, currentAlarmId)
            putExtra(EXTRA_ALARM_LABEL, title)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            0,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissPi = buildActionPi(ACTION_DISMISS, 2, currentAlarmId)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("Nhấn để mở màn hình tắt hoặc hoãn báo thức")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)

        if (canSnooze) {
            val snoozePi = buildActionPi(ACTION_SNOOZE, 1, currentAlarmId)
            builder.addAction(0, "Hoãn 9p", snoozePi)
        }
        builder.addAction(0, "Tắt báo thức", dismissPi)

        alarmRingingState.markRinging(currentAlarmId, title)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else 0

        ServiceCompat.startForeground(this, NOTIFICATION_ID, builder.build(), type)

        // Khi màn hình đang sáng hoặc app ở foreground, Android không tự bật fullScreenIntent;
        // chủ động gọi startActivity để luôn hiện giao diện tắt chuông.
        runCatching { startActivity(fullScreenIntent) }
            .onFailure { Log.w(TAG, "Failed to launch AlarmRingingActivity directly", it) }
    }

    private suspend fun startPlaybackAndVibration(alarmId: Long) {
        val config = withContext(Dispatchers.IO) {
            if (alarmId != -1L) sleepScheduleManager.getAlarmById(alarmId) else null
        }
        val prefs = withContext(Dispatchers.IO) { userPreferencesRepository.getSnapshot() }
        val customUri = prefs.alarmRingtoneUri?.let { Uri.parse(it) }

        val uri = config?.ringtoneUri?.let { Uri.parse(it) }
            ?: customUri
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val fadeSeconds = resolveFadeSeconds(config?.gentleFadeSeconds)
        requestAlarmAudioFocus()

        runCatching {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmRingingService, uri)
                isLooping = true
                prepare()
                setVolume(0.30f, 0.30f)
                start()
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to start alarm MediaPlayer with URI: $uri", err)
        }

        fadeJob?.cancel()
        fadeJob = scope.launch {
            val steps = fadeSeconds * 2
            for (i in 1..steps) {
                val progress = i.toFloat() / steps
                val vol = (0.30f + 0.70f * progress).coerceIn(0.30f, 1.0f)
                mediaPlayer?.setVolume(vol, vol)
                delay(500L)
            }
        }

        if (config?.vibrateEnabled != false) {
            startVibration()
        }

        gestureJob?.cancel()
        if (alarmId != -1L && config?.snoozeGestureEnabled != false) {
            gestureJob = scope.launch {
                if (nightTrackingController.state.value.isTracking) {
                    sleepSensing.gestureSnoozeEvents.collect {
                        val snoozeIntent = Intent(this@AlarmRingingService, AlarmRingingService::class.java).apply {
                            action = ACTION_SNOOZE
                            putExtra(AlarmContract.EXTRA_ALARM_ID, alarmId)
                        }
                        startService(snoozeIntent)
                    }
                }
            }
        }
    }

    private fun requestAlarmAudioFocus() {
        val manager = (audioManager ?: getSystemService(AudioManager::class.java)).also {
            audioManager = it
        } ?: return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        audioFocusRequest = req
        runCatching { manager.requestAudioFocus(req) }
            .onFailure { Log.w(TAG, "Failed to request alarm audio focus", it) }
    }

    private fun abandonAlarmAudioFocus() {
        audioFocusRequest?.let { req ->
            runCatching { audioManager?.abandonAudioFocusRequest(req) }
                .onFailure { Log.w(TAG, "Failed to abandon alarm audio focus", it) }
        }
        audioFocusRequest = null
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        val pattern = longArrayOf(0, 500, 200, 500, 200, 500, 800)
        vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenSleep::AlarmRingingWakeLock").apply {
                setReferenceCounted(false)
                acquire(RING_WAKELOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }.onFailure { Log.w(TAG, "Failed to release alarm WakeLock", it) }
        wakeLock = null
    }

    private fun stopSelfGracefully() {
        fadeJob?.cancel()
        gestureJob?.cancel()
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }.onFailure { Log.w(TAG, "Error stopping alarm MediaPlayer", it) }
        mediaPlayer = null
        vibrator?.cancel()
        abandonAlarmAudioFocus()
        releaseWakeLock()
        alarmRingingState.markStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        fadeJob?.cancel()
        gestureJob?.cancel()
        runCatching { mediaPlayer?.release() }
            .onFailure { Log.w(TAG, "Error releasing MediaPlayer on destroy", it) }
        mediaPlayer = null
        vibrator?.cancel()
        abandonAlarmAudioFocus()
        releaseWakeLock()
        alarmRingingState.markStopped()
        scope.cancel()
        super.onDestroy()
    }

    private fun buildActionPi(action: String, reqCode: Int, alarmId: Long): PendingIntent {
        val intent = Intent(this, AlarmRingingService::class.java).apply {
            this.action = action
            putExtra(AlarmContract.EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(CHANNEL_ID, "Báo thức OpenSleep", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                runCatching { setBypassDnd(true) }
                    .onFailure { Log.d(TAG, "setBypassDnd unavailable", it) }
            }
            manager.createNotificationChannel(channel)
        }
    }
}
