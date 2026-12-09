package org.opensleep.app.ui.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import org.opensleep.app.service.alarm.AlarmContract
import org.opensleep.app.service.alarm.AlarmRingingService
import org.opensleep.app.service.alarm.AlarmRingingState
import org.opensleep.app.ui.theme.OpenSleepTheme
import org.opensleep.app.ui.theme.SleepPalette
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@AndroidEntryPoint
class AlarmRingingActivity : ComponentActivity() {

    @Inject lateinit var alarmRingingState: AlarmRingingState

    private val alarmIdState = mutableLongStateOf(-1L)
    private val alarmLabelState = mutableStateOf("Đã đến giờ thức dậy")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        applyIntentExtras(intent)

        setContent {
            OpenSleepTheme {
                val ringingState by alarmRingingState.state.collectAsState()
                var sawRinging by remember { mutableStateOf(ringingState.isRinging) }
                LaunchedEffect(ringingState.isRinging) {
                    if (ringingState.isRinging) {
                        sawRinging = true
                    } else if (sawRinging) {
                        finish()
                    }
                }

                // Chặn nút Back để tránh đóng nhầm màn hình trong khi chuông vẫn reo
                BackHandler(enabled = true) { }

                var currentTime by remember { mutableStateOf(LocalTime.now()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        currentTime = LocalTime.now()
                        delay(1000L)
                    }
                }

                val activeAlarmId = if (ringingState.isRinging) ringingState.alarmId else alarmIdState.longValue
                val activeLabel = if (ringingState.isRinging) ringingState.label else alarmLabelState.value
                val canSnooze = if (ringingState.isRinging) ringingState.canSnooze else (activeAlarmId != -1L)

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = SleepPalette.BackgroundDark
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(top = 20.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = SleepPalette.StageRem.copy(alpha = 0.15f),
                                modifier = Modifier.size(80.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = SleepPalette.StageRem,
                                        modifier = Modifier.size(42.dp)
                                    )
                                }
                            }

                            Text(
                                text = activeLabel,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = SleepPalette.OnBackground,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = currentTime.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                                fontSize = 54.sp,
                                fontWeight = FontWeight.Light,
                                color = SleepPalette.OnBackground
                            )

                            Text(
                                text = "Nhấn nút bên dưới để tắt chuông và hoàn tất phiên ngủ.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SleepPalette.OnBackgroundMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Button(
                                onClick = {
                                    val dismissIntent = Intent(this@AlarmRingingActivity, AlarmRingingService::class.java).apply {
                                        action = AlarmRingingService.ACTION_DISMISS
                                    }
                                    runCatching { startService(dismissIntent) }
                                        .onFailure { Log.w("AlarmRingingActivity", "Failed to send dismiss intent", it) }
                                    finish()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SleepPalette.OptimalGreen,
                                    contentColor = SleepPalette.BackgroundDark
                                ),
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(60.dp)
                            ) {
                                Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(22.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Tôi đã thức dậy · Tắt báo thức",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (canSnooze) {
                                OutlinedButton(
                                    onClick = {
                                        val snoozeIntent = Intent(this@AlarmRingingActivity, AlarmRingingService::class.java).apply {
                                            action = AlarmRingingService.ACTION_SNOOZE
                                            putExtra(AlarmContract.EXTRA_ALARM_ID, activeAlarmId)
                                        }
                                        runCatching { startService(snoozeIntent) }
                                            .onFailure { Log.w("AlarmRingingActivity", "Failed to send snooze intent", it) }
                                        finish()
                                    },
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = SleepPalette.OnBackgroundMuted
                                    )
                                ) {
                                    Text("Hoãn báo thức 9 phút (Snooze)", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntentExtras(intent)
    }

    private fun applyIntentExtras(intent: Intent?) {
        alarmIdState.longValue = intent?.getLongExtra(AlarmContract.EXTRA_ALARM_ID, -1L) ?: -1L
        alarmLabelState.value = intent?.getStringExtra(AlarmRingingService.EXTRA_ALARM_LABEL)
            ?: "Đã đến giờ thức dậy"
    }
}
