package org.opensleep.app.service.tracking

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.WakeMode
import javax.inject.Inject

@AndroidEntryPoint
class NightTimeService : Service() {

    @Inject lateinit var nightTrackingController: NightTrackingController

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        const val ACTION_START_TRACKING = "org.opensleep.app.ACTION_START_TRACKING"
        const val ACTION_STOP_TRACKING = "org.opensleep.app.ACTION_STOP_TRACKING"
        const val EXTRA_SESSION_TYPE = "extra_session_type"
        const val EXTRA_WAKE_MODE = "extra_wake_mode"
        const val EXTRA_NAP_DURATION_MIN = "extra_nap_duration_min"

        private const val CHANNEL_ID = "opensleep_tracking_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKELOCK_TIMEOUT_MS = 12 * 60 * 60 * 1000L // Tối đa 12 giờ
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_TRACKING -> {
                if (nightTrackingController.isRunning) return START_STICKY
                val typeName = intent.getStringExtra(EXTRA_SESSION_TYPE)
                val sessionType = runCatching { SessionType.valueOf(typeName ?: "NIGHT") }
                    .getOrDefault(SessionType.NIGHT)
                val wakeModeName = intent.getStringExtra(EXTRA_WAKE_MODE)
                val wakeMode = runCatching { WakeMode.valueOf(wakeModeName ?: "NATURAL_NO_ALARM") }
                    .getOrDefault(WakeMode.NATURAL_NO_ALARM)
                val napDurationMin = intent.getIntExtra(EXTRA_NAP_DURATION_MIN, -1)

                acquireWakeLock()
                promoteToForeground()
                nightTrackingController.start(serviceScope, sessionType, wakeMode, napDurationMin)
            }
            ACTION_STOP_TRACKING -> {
                if (nightTrackingController.state.value.isTracking) {
                    serviceScope.launch {
                        nightTrackingController.stopAndFinalize()
                        releaseWakeLock()
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                } else {
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    private fun promoteToForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "Theo dõi giấc ngủ", NotificationManager.IMPORTANCE_LOW)
            manager.createNotificationChannel(ch)
        }

        val stopIntent = Intent(this, NightTimeService::class.java).apply { action = ACTION_STOP_TRACKING }
        val stopPi = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("OpenSleep đang theo dõi giấc ngủ")
            .setContentText("Xử lý 100% cục bộ, không kết nối mạng")
            .setOngoing(true)
            .addAction(0, "Thức dậy & Lưu", stopPi)
            .build()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else 0

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenSleep::NightTimeWakeLock").apply {
                setReferenceCounted(false)
                acquire(WAKELOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
