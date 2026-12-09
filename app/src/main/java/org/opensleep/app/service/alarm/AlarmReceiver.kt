package org.opensleep.app.service.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.opensleep.app.service.tracking.NightTrackingController
import javax.inject.Inject

@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var nightTrackingController: NightTrackingController
    @Inject lateinit var sleepScheduleManager: SleepScheduleManager

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(AlarmContract.EXTRA_ALARM_ID, -1L)
        if (alarmId == -1L) return

        when (intent.action) {
            AlarmContract.ACTION_ENTER_SMART_WINDOW -> {
                // Báo cho NightTrackingController biết đã vào cửa sổ đánh thức nhẹ
                nightTrackingController.enterSmartWakeWindow(alarmId)
            }
            AlarmContract.ACTION_TRIGGER_HARD_ALARM -> {
                val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
                    action = AlarmRingingService.ACTION_START_RINGING
                    putExtra(AlarmContract.EXTRA_ALARM_ID, alarmId)
                }
                ContextCompat.startForegroundService(context, serviceIntent)

                // Nếu là báo thức lặp lại theo tuần -> tự đặt lịch cho tuần kế tiếp
                val isSnooze = intent.getBooleanExtra(AlarmContract.EXTRA_IS_SNOOZE, false)
                if (!isSnooze) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            sleepScheduleManager.rescheduleRecurringIfNeeded(alarmId)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
        }
    }
}
