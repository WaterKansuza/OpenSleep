package org.opensleep.app.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WorkHistory
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import org.opensleep.app.R
import org.opensleep.app.core.util.AlarmPermissionHelper
import org.opensleep.app.core.util.AppUpdateInfo
import org.opensleep.app.ui.theme.SleepPalette

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(
    uiState: TodayUiState,
    liveWaveFlow: Flow<Float>,
    onSelectSleepMode: (TodaySleepModeOption) -> Unit,
    onUpdateBedtime: (Int, Int) -> Unit,
    onResetBedtime: () -> Unit,
    onUpdateWakeTime: (Int, Int) -> Unit,
    onToggleSmartWake: (Boolean) -> Unit,
    onUpdateWorkNight: (Boolean, Int?, Int?) -> Unit = { _, _, _ -> },
    onStartSleep: () -> Unit,
    onStopTracking: () -> Unit,
    onStartPowerNap: () -> Unit = {},
    onQuickFeeling: (Long, Int) -> Unit,
    onSubmitCheckIn: (Long, Int, Set<Long>, String) -> Unit,
    onDismissCheckIn: () -> Unit,
    availableUpdate: AppUpdateInfo? = null,
    onOpenUpdateSettings: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    permissionCheckTick: Int = 0,
    modifier: Modifier = Modifier
) {
    if (uiState.tracking.isTracking) {
        NightstandTrackingOverlay(
            uiState = uiState,
            liveWaveFlow = liveWaveFlow,
            onStopTracking = onStopTracking
        )
        return
    }

    val context = LocalContext.current
    val canFullScreen = remember(permissionCheckTick) { AlarmPermissionHelper.canUseFullScreenIntent(context) }
    val notificationsEnabled = remember(permissionCheckTick) { AlarmPermissionHelper.areNotificationsEnabled(context) }
    var showWakePicker by remember { mutableStateOf(false) }
    var showBedtimePicker by remember { mutableStateOf(false) }
    var showWorkEndPicker by remember { mutableStateOf(false) }

    val rec = uiState.recommendation
    val bedTotalMin = rec?.recommendedBedtimeMinutesOfDay ?: (22 * 60 + 30)
    val bedHour = bedTotalMin / 60
    val bedMinute = bedTotalMin % 60
    val wakeTotalMin = rec?.targetWakeMinutesOfDay ?: (6 * 60 + 45)
    val wakeHour = wakeTotalMin / 60
    val wakeMinute = wakeTotalMin % 60

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SleepPalette.BackgroundDark)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = SleepPalette.OnBackground
                )
                Text(
                    text = stringResource(R.string.today_subtitle),
                    style = MaterialTheme.typography.labelMedium,
                    color = SleepPalette.OnBackgroundMuted
                )
            }
            Icon(
                imageVector = Icons.Rounded.NightsStay,
                contentDescription = null,
                tint = SleepPalette.StageRem,
                modifier = Modifier.size(26.dp)
            )
        }

        if (!notificationsEnabled || !canFullScreen) {
            Surface(
                color = SleepPalette.DebtHigh.copy(alpha = 0.14f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SleepPalette.DebtHigh.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Alarm, contentDescription = null, tint = SleepPalette.DebtHigh)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (!notificationsEnabled) "Thông báo đang bị tắt" else "Thiếu quyền hiện màn hình tắt chuông",
                            color = SleepPalette.OnBackground,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Cấp quyền để báo thức tự bật màn hình dừng chuông khi đến giờ.",
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    TextButton(
                        onClick = {
                            val intent = if (!notificationsEnabled) {
                                AlarmPermissionHelper.buildAppNotificationSettingsIntent(context)
                            } else {
                                AlarmPermissionHelper.buildManageFullScreenIntentSettingsIntent(context)
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    ) {
                        Text("Bật ngay", color = SleepPalette.DebtHigh, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        availableUpdate?.let { upd ->
            Surface(
                color = SleepPalette.SurfaceElevated,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SleepPalette.StageRem.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = SleepPalette.StageRem)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.update_banner_title, upd.latestTag),
                            color = SleepPalette.OnBackground,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.update_banner_subtitle),
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    TextButton(onClick = onOpenUpdateSettings) {
                        Text(stringResource(R.string.update_action_install), color = SleepPalette.StageRem)
                    }
                    TextButton(onClick = onDismissUpdate) {
                        Text(stringResource(R.string.update_action_dismiss), color = SleepPalette.OnBackgroundMuted)
                    }
                }
            }
        }

        // Energy Score + Debt Confidence + High-Debt Safety Caution
        TodayEnergyAndDebtCard(
            analysis = uiState.analysis,
            energyScore = uiState.energyScore,
            chronotype = uiState.chronotype
        )

        // Sleep Window & Work Night Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            uiState.selectedSleepMode == TodaySleepModeOption.NAP ->
                                stringResource(R.string.today_nap_header)
                            rec?.isWorkNightApplied == true ->
                                stringResource(R.string.today_work_night_title)
                            rec?.isCustomBedtimeActive == true -> "Giờ đi ngủ đã chọn"
                            else -> "Giờ đi ngủ đề xuất"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = SleepPalette.OnBackgroundMuted
                    )
                    if (uiState.selectedSleepMode != TodaySleepModeOption.NAP && rec?.isCustomBedtimeActive == true) {
                        TextButton(
                            onClick = onResetBedtime,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Về đề xuất", style = MaterialTheme.typography.labelSmall, color = SleepPalette.StageRem)
                        }
                    }
                }

                if (uiState.selectedSleepMode == TodaySleepModeOption.NAP) {
                    Text(
                        text = stringResource(R.string.today_nap_duration, uiState.powerNapDurationMin),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SleepPalette.OnBackground
                    )
                    Text(
                        text = stringResource(R.string.today_nap_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = SleepPalette.OnBackgroundMuted
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !uiState.workNightEnabled) { showBedtimePicker = true },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = String.format(LocalLocale.current.platformLocale, "%02d:%02d", bedHour, bedMinute),
                            fontSize = 48.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SleepPalette.OnBackground
                        )
                        if (!uiState.workNightEnabled) {
                            Text(
                                text = "Chạm đặt phút",
                                style = MaterialTheme.typography.labelMedium,
                                color = SleepPalette.StageRem,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }
                    }

                    val plannedMin = rec?.plannedSleepMinutes ?: 480
                    val needMin = rec?.personalSleepNeedMinutes ?: 480
                    val latencyMin = rec?.estimatedLatencyMinutes ?: 15
                    Text(
                        text = "Dự kiến ngủ ${plannedMin / 60}h ${plannedMin % 60}p · Mục tiêu ${needMin / 60}h ${needMin % 60}p · Độ trễ ~${latencyMin}p",
                        style = MaterialTheme.typography.bodySmall,
                        color = SleepPalette.OnBackgroundMuted
                    )

                    rec?.anchorWindow?.let { anchor ->
                        Surface(
                            color = SleepPalette.SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.today_anchor_badge,
                                    formatClock(anchor.startMin),
                                    formatClock(anchor.endMin)
                                ) + if (!anchor.isOverlappingPlannedSleep) " (chưa trùng khung ngủ dự kiến)" else "",
                                color = if (anchor.isOverlappingPlannedSleep) SleepPalette.OptimalGreen else SleepPalette.WarningAmber,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // Work Night Toggle (1.2-J)
                    Surface(
                        color = SleepPalette.BackgroundCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (uiState.workNightEnabled) SleepPalette.StageRem.copy(alpha = 0.45f)
                            else Color.White.copy(alpha = 0.08f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.WorkHistory, contentDescription = null, tint = SleepPalette.StageRem)
                                    Column {
                                        Text(
                                            text = stringResource(R.string.today_work_night_title),
                                            color = SleepPalette.OnBackground,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = stringResource(R.string.today_work_night_subtitle),
                                            color = SleepPalette.OnBackgroundMuted,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                Switch(
                                    checked = uiState.workNightEnabled,
                                    onCheckedChange = { onUpdateWorkNight(it, null, null) }
                                )
                            }
                            if (uiState.workNightEnabled) {
                                TextButton(onClick = { showWorkEndPicker = true }) {
                                    Text(
                                        text = stringResource(
                                            R.string.today_work_end_label,
                                            String.format(
                                                LocalLocale.current.platformLocale,
                                                "%02d:%02d",
                                                uiState.workNightEndHour,
                                                uiState.workNightEndMinute
                                            )
                                        ),
                                        color = SleepPalette.StageRem,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    rec?.debtRecoverySuggestion?.let { suggestion ->
                        Surface(
                            color = SleepPalette.SurfaceElevated,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, SleepPalette.StarGold.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = suggestion,
                                color = SleepPalette.StarGold,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }

                    Surface(
                        color = SleepPalette.BackgroundCard,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !uiState.workNightEnabled) { showWakePicker = true }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = if (rec?.isWeekendScheduleApplied == true) {
                                        "Giờ thức dậy (Ngày nghỉ)"
                                    } else {
                                        "Giờ thức dậy mục tiêu"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SleepPalette.OnBackgroundMuted
                                )
                                Text(
                                    text = String.format(LocalLocale.current.platformLocale, "%02d:%02d", wakeHour, wakeMinute),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = SleepPalette.OnBackground
                                )
                            }
                            if (!uiState.workNightEnabled) {
                                Text(
                                    text = "Chạm đặt phút",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SleepPalette.StageRem
                                )
                            }
                        }
                    }
                }
            }
        }

        // Start Sleep Mode & CTA
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Chọn chế độ ngủ",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SleepPalette.OnBackground
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SleepModeOptionTile(
                        title = "Có báo thức",
                        subtitle = if (uiState.smartWakeEnabled) "Smart Wake" else "Đúng giờ",
                        icon = Icons.Rounded.Alarm,
                        accent = SleepPalette.StageRem,
                        selected = uiState.selectedSleepMode == TodaySleepModeOption.ALARM,
                        onClick = { onSelectSleepMode(TodaySleepModeOption.ALARM) },
                        modifier = Modifier.weight(1f)
                    )
                    SleepModeOptionTile(
                        title = "Không chuông",
                        subtitle = "Dậy tự nhiên",
                        icon = Icons.Rounded.NotificationsOff,
                        accent = SleepPalette.OptimalGreen,
                        selected = uiState.selectedSleepMode == TodaySleepModeOption.NO_ALARM,
                        onClick = { onSelectSleepMode(TodaySleepModeOption.NO_ALARM) },
                        modifier = Modifier.weight(1f)
                    )
                    SleepModeOptionTile(
                        title = "Ngủ trưa",
                        subtitle = "Nap ${uiState.powerNapDurationMin}p",
                        icon = Icons.Rounded.Coffee,
                        accent = SleepPalette.StarGold,
                        selected = uiState.selectedSleepMode == TodaySleepModeOption.NAP,
                        onClick = { onSelectSleepMode(TodaySleepModeOption.NAP) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (uiState.selectedSleepMode == TodaySleepModeOption.ALARM) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Smart Wake", color = SleepPalette.OnBackground, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Đánh thức nhẹ trong cửa sổ ${uiState.effectiveSmartWindowMin}p",
                                color = SleepPalette.OnBackgroundMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Switch(checked = uiState.smartWakeEnabled, onCheckedChange = onToggleSmartWake)
                    }
                }

                if (uiState.selectedSleepMode != TodaySleepModeOption.NAP) {
                    OutlinedButton(
                        onClick = onStartPowerNap,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SleepPalette.StarGold.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = SleepPalette.StarGold.copy(alpha = 0.08f),
                            contentColor = SleepPalette.StarGold
                        )
                    ) {
                        Icon(Icons.Rounded.Coffee, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Power Nap ${uiState.powerNapDurationMin}p", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = onStartSleep,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = SleepPalette.SurfaceElevated,
                        contentColor = SleepPalette.OnBackground
                    )
                ) {
                    Text(
                        text = when (uiState.selectedSleepMode) {
                            TodaySleepModeOption.NAP ->
                                stringResource(R.string.today_start_nap, uiState.powerNapDurationMin)
                            TodaySleepModeOption.ALARM ->
                                stringResource(
                                    R.string.today_start_alarm,
                                    String.format(LocalLocale.current.platformLocale, "%02d:%02d", wakeHour, wakeMinute)
                                )
                            TodaySleepModeOption.NO_ALARM ->
                                stringResource(R.string.today_start_no_alarm)
                        },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
            }
        }

        // Circadian Rhythm Forecast (1.2-C), Caffeine & Light Guidance (1.2-D, E),
        // Strategic Nap (1.2-F), Capped Repayment Plan (1.2-G)
        uiState.analysis?.let { analysis ->
            CircadianForecastCard(forecast = analysis.circadianForecast)
        }

        rec?.let { recommendation ->
            NightOwlGuidanceCards(recommendation = recommendation)
        }

        uiState.pendingCheckInSessionId?.let { sessionId ->
            if (!uiState.optionalCheckInEnabled) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Phiên ngủ vừa được lưu",
                            color = SleepPalette.OnBackground,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onQuickFeeling(sessionId, 5) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Tôi thấy khỏe", color = SleepPalette.OptimalGreen)
                            }
                            OutlinedButton(
                                onClick = { onQuickFeeling(sessionId, 2) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("Tôi vẫn mệt", color = SleepPalette.StarGold)
                            }
                        }
                        TextButton(
                            onClick = onDismissCheckIn,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Bỏ qua", color = SleepPalette.OnBackgroundMuted)
                        }
                    }
                }
            } else {
                MorningCheckInDialog(
                    notes = uiState.availableNotes,
                    onSubmit = { score, noteIds, dream -> onSubmitCheckIn(sessionId, score, noteIds, dream) },
                    onDismiss = onDismissCheckIn
                )
            }
        }
    }

    if (showBedtimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = bedHour,
            initialMinute = bedMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showBedtimePicker = false },
            title = { Text("Chọn giờ đi ngủ (từng phút)") },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateBedtime(pickerState.hour, pickerState.minute)
                    showBedtimePicker = false
                }) { Text("Xác nhận") }
            },
            dismissButton = {
                TextButton(onClick = { showBedtimePicker = false }) { Text("Hủy") }
            },
            text = { TimePicker(state = pickerState) }
        )
    }

    if (showWakePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = wakeHour,
            initialMinute = wakeMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showWakePicker = false },
            title = { Text("Chọn giờ thức dậy (từng phút)") },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateWakeTime(pickerState.hour, pickerState.minute)
                    showWakePicker = false
                }) { Text("Xác nhận") }
            },
            dismissButton = {
                TextButton(onClick = { showWakePicker = false }) { Text("Hủy") }
            },
            text = { TimePicker(state = pickerState) }
        )
    }

    if (showWorkEndPicker) {
        val pickerState = rememberTimePickerState(
            initialHour = uiState.workNightEndHour,
            initialMinute = uiState.workNightEndMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showWorkEndPicker = false },
            title = { Text(stringResource(R.string.today_work_night_title)) },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateWorkNight(true, pickerState.hour, pickerState.minute)
                    showWorkEndPicker = false
                }) { Text("Xác nhận") }
            },
            dismissButton = {
                TextButton(onClick = { showWorkEndPicker = false }) { Text("Hủy") }
            },
            text = { TimePicker(state = pickerState) }
        )
    }
}
