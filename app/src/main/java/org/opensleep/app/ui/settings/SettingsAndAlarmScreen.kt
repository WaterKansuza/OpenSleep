package org.opensleep.app.ui.settings

import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.opensleep.app.BuildConfig
import org.opensleep.app.R
import org.opensleep.app.core.util.AlarmPermissionHelper
import org.opensleep.app.core.util.BatteryOptimizationHelper
import org.opensleep.app.core.util.DownloadUpdateState
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.ui.theme.SleepPalette

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsAndAlarmScreen(
    uiState: SettingsUiState,
    onUpdateWeekdayWakeTime: (Int, Int) -> Unit,
    onUpdateWeekendSchedule: (Boolean, Int?, Int?) -> Unit,
    onToggleRestDay: (Int) -> Unit,
    onToggleOptionalCheckIn: (Boolean) -> Unit,
    onToggleBedtimeReminder: (Boolean) -> Unit,
    onSelectWindDownLead: (Int) -> Unit = {},
    onToggleCaffeineReminder: (Boolean, Int?) -> Unit = { _, _ -> },
    onUpdateAnchorSleep: (Boolean, Int?, Int?) -> Unit = { _, _, _ -> },
    onSelectChronotypeMode: (String) -> Unit = {},
    onSubmitChronotypeQuiz: (List<Int>) -> Unit = {},
    onToggleSoundClassification: (Boolean) -> Unit,
    onSelectSoundRetentionDays: (Int) -> Unit,
    onToggleSonarExperimental: (Boolean) -> Unit = {},
    onSelectFontKey: (String) -> Unit,
    onUpdateSleepNeed: (Int) -> Unit,
    onToggleAutoCalibrate: (Boolean) -> Unit,
    onSetPowerNapDuration: (Int) -> Unit = {},
    onSetAlarmRingtone: (String?, String?) -> Unit = { _, _ -> },
    onSaveCustomAlarm: (AlarmConfigEntity) -> Unit = {},
    onToggleAlarm: (AlarmConfigEntity, Boolean) -> Unit,
    onDeleteAlarm: (AlarmConfigEntity) -> Unit,
    onRunCalibration: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadAndInstallUpdate: (Context) -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onExportBackup: (Uri, String?) -> Unit,
    onImportBackup: (Uri, String?) -> Unit,
    onCheckBackupEncrypted: suspend (Uri) -> Boolean,
    onClearMessage: () -> Unit,
    permissionCheckTick: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingExportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var backupPassphraseInput by remember { mutableStateOf("") }
    var editingAlarm by remember { mutableStateOf<AlarmConfigEntity?>(null) }
    var showChronotypeQuiz by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            backupPassphraseInput = ""
            pendingExportUri = uri
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                if (onCheckBackupEncrypted(uri)) {
                    backupPassphraseInput = ""
                    pendingImportUri = uri
                } else {
                    onImportBackup(uri, null)
                }
            }
        }
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                val ringtone = RingtoneManager.getRingtone(context, uri)
                val title = ringtone?.getTitle(context) ?: "Ringtone"
                onSetAlarmRingtone(uri.toString(), title)
            } else {
                onSetAlarmRingtone(null, null)
            }
        }
    }

    var pickWeekdayWake by remember { mutableStateOf(false) }
    var pickWeekendWake by remember { mutableStateOf(false) }
    var pickAnchorStart by remember { mutableStateOf(false) }
    val prefs = uiState.preferences

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SleepPalette.BackgroundDark)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = SleepPalette.OnBackground
        )

        uiState.statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceElevated)) {
                Row(
                    Modifier.padding(14.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, color = SleepPalette.OptimalGreen, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onClearMessage) { Text("OK") }
                }
            }
        }

        if (BuildConfig.ENABLE_SELF_UPDATER && uiState.isUpdaterSupported) {
            GitHubUpdaterCard(
                uiState = uiState,
                context = context,
                onToggleAutoCheckUpdates = onToggleAutoCheckUpdates,
                onDownloadAndInstallUpdate = onDownloadAndInstallUpdate,
                onCheckUpdates = onCheckUpdates
            )
        }

        // 1. Wake Schedule, Rest Days, Wind-down & Check-in
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Lịch thức dậy & Nhắc chuẩn bị ngủ", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                Surface(
                    onClick = { pickWeekdayWake = true },
                    color = SleepPalette.BackgroundCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Ngày đi làm / đi học", color = SleepPalette.OnBackground)
                        Text(
                            text = String.format(LocalLocale.current.platformLocale, "%02d:%02d", prefs.weekdayWakeHour, prefs.weekdayWakeMinute),
                            color = SleepPalette.StageRem,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Giờ dậy riêng cho ngày nghỉ", color = SleepPalette.OnBackground)
                    Switch(
                        checked = prefs.weekendScheduleEnabled,
                        onCheckedChange = { onUpdateWeekendSchedule(it, null, null) }
                    )
                }
                if (prefs.weekendScheduleEnabled) {
                    Surface(
                        onClick = { pickWeekendWake = true },
                        color = SleepPalette.BackgroundCard,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Giờ dậy ngày nghỉ", color = SleepPalette.OnBackground)
                            Text(
                                text = String.format(LocalLocale.current.platformLocale, "%02d:%02d", prefs.weekendWakeHour, prefs.weekendWakeMinute),
                                color = SleepPalette.StarGold,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text("Chọn các ngày nghỉ trong tuần:", style = MaterialTheme.typography.labelSmall, color = SleepPalette.OnBackgroundMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").forEachIndexed { idx, label ->
                            val isRest = (prefs.restDaysBitmask and (1 shl idx)) != 0
                            FilterChip(
                                selected = isRest,
                                onClick = { onToggleRestDay(idx) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Nhắc chuẩn bị ngủ (Wind-down)", color = SleepPalette.OnBackground)
                        Text(
                            text = "Lặp hằng ngày (${prefs.windDownLeadMinutes}p trước giờ ngủ), có nút hoãn 15p",
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = prefs.bedtimeReminderEnabled, onCheckedChange = onToggleBedtimeReminder)
                }
                if (prefs.bedtimeReminderEnabled) {
                    Text(stringResource(R.string.settings_winddown_lead), style = MaterialTheme.typography.labelSmall, color = SleepPalette.OnBackgroundMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(30, 45, 60).forEach { mins ->
                            FilterChip(
                                selected = prefs.windDownLeadMinutes == mins,
                                onClick = { onSelectWindDownLead(mins) },
                                label = { Text("${mins}p") }
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Bật hộp thoại Check-in buổi sáng", color = SleepPalette.OnBackground)
                        Text(
                            text = "Tắt mặc định: chỉ hiện 2 nút chọn nhanh không ép buộc",
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = prefs.optionalCheckInEnabled, onCheckedChange = onToggleOptionalCheckIn)
                }
            }
        }

        // 2. Night-Owl & Chronotype Settings
        NightOwlSettingsSection(
            prefs = prefs,
            onSelectChronotypeMode = onSelectChronotypeMode,
            onOpenQuiz = { showChronotypeQuiz = true },
            onToggleAnchorSleep = { enabled -> onUpdateAnchorSleep(enabled, null, null) },
            onPickAnchorTime = { pickAnchorStart = true },
            onToggleCaffeineReminder = { enabled -> onToggleCaffeineReminder(enabled, null) },
            onSelectCaffeineHours = { hrs -> onToggleCaffeineReminder(true, hrs) }
        )

        // 3. Battery, AI & Privacy
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.settings_battery_ai_title), color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Phân loại tiếng ngáy YAMNet AI", color = SleepPalette.OnBackground)
                        Text(
                            text = "Chỉ chạy TFLite khi tiếng vượt nền +12 dB; tắt để tiết kiệm pin tối đa",
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = prefs.soundClassificationEnabled, onCheckedChange = onToggleSoundClassification)
                }
                Text("Tự dọn sự kiện âm thanh cũ (giữ nguyên lịch sử giờ ngủ):", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7 to "7 ngày", 14 to "14 ngày", 30 to "30 ngày", 0 to "Giữ mãi").forEach { (days, lbl) ->
                        FilterChip(
                            selected = prefs.soundRetentionDays == days,
                            onClick = { onSelectSoundRetentionDays(days) },
                            label = { Text(lbl) }
                        )
                    }
                }
            }
        }

        // 4. Typography (Real bundled TTFs)
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Kiểu chữ hiển thị", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "sans" to "Sans mặc định",
                        "be_vietnam_pro" to "Be Vietnam Pro",
                        "nunito" to "Nunito",
                        "serif" to "Serif dịu mắt"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = prefs.fontKey == key,
                            onClick = { onSelectFontKey(key) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // 5. Personal Sleep Need (Min = 390 matching SleepDebtEngine, updates only onValueChangeFinished)
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Nhu cầu ngủ cá nhân", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                val persistedNeed = uiState.profile.targetSleepNeedMinutes.coerceIn(390, 600)
                var sliderNeed by remember(persistedNeed) { mutableFloatStateOf(persistedNeed.toFloat()) }
                val displayNeed = sliderNeed.toInt()
                Text("Mục tiêu gốc: ${displayNeed / 60}h ${displayNeed % 60}p/đêm", color = SleepPalette.OnBackgroundMuted)
                Slider(
                    value = sliderNeed,
                    onValueChange = { sliderNeed = it },
                    onValueChangeFinished = { onUpdateSleepNeed(sliderNeed.toInt()) },
                    valueRange = 390f..600f,
                    steps = 13
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tự học nhu cầu thật (Auto-Calibrate)", color = SleepPalette.OnBackground)
                        Text(
                            text = "Đang hiệu chuẩn: ${uiState.profile.calibratedSleepNeedMinutes / 60}h ${uiState.profile.calibratedSleepNeedMinutes % 60}p",
                            color = SleepPalette.StageRem,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = uiState.profile.autoCalibrateEnabled, onCheckedChange = onToggleAutoCalibrate)
                }
            }
        }

        // 6. Recurring & Custom Alarms CRUD
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Lịch báo thức", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                    FilledTonalButton(onClick = {
                        editingAlarm = AlarmConfigEntity(
                            label = "Báo thức",
                            hour = prefs.weekdayWakeHour,
                            minute = prefs.weekdayWakeMinute
                        )
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.settings_add_alarm))
                    }
                }
                if (uiState.alarms.isEmpty()) {
                    Text("Chưa có báo thức nào.", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    uiState.alarms.forEach { alarm ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { editingAlarm = alarm }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${String.format(LocalLocale.current.platformLocale, "%02d:%02d", alarm.hour, alarm.minute)} · ${alarm.label}",
                                    color = SleepPalette.OnBackground,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                val repeatStr = formatRepeatDays(alarm.daysOfWeekBitmask)
                                Text(
                                    text = "Smart Wake: ${alarm.smartWindowMinutes}p · $repeatStr",
                                    color = SleepPalette.OnBackgroundMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = alarm.isEnabled, onCheckedChange = { onToggleAlarm(alarm, it) })
                                IconButton(onClick = { onDeleteAlarm(alarm) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = SleepPalette.OnBackgroundMuted)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Ringtone & Power Nap
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Chuông báo thức & Chợp mắt", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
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
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = SleepPalette.StageRem)
                        Text(
                            text = uiState.preferences.alarmRingtoneTitle ?: "Mặc định hệ thống",
                            color = SleepPalette.OnBackground,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Chọn chuông báo thức")
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                uiState.preferences.alarmRingtoneUri?.let {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it))
                                }
                            }
                            ringtoneLauncher.launch(intent)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Đổi chuông")
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                Text("Thời lượng Power Nap trưa:", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15 to "15p", 20 to "20p", 25 to "25p", 30 to "30p").forEach { (duration, label) ->
                        FilterChip(
                            selected = uiState.preferences.powerNapDurationMinutes == duration,
                            onClick = { onSetPowerNapDuration(duration) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 8. Experimental Sonar & Background Permissions
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_sonar_experimental), color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                        Text(
                            text = stringResource(R.string.settings_sonar_yamnet_note),
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(checked = prefs.sonarExperimentalEnabled, onCheckedChange = onToggleSonarExperimental)
                }
                Button(onClick = onRunCalibration, enabled = !uiState.isCalibrating, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Sensors, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (uiState.isCalibrating) "Đang đo sóng 18.75 kHz..." else "Kiểm tra Loa & Mic (2.5 giây)")
                }
                uiState.lastCalibSnrDb?.let { snr ->
                    Text("SNR: ${String.format(LocalLocale.current.platformLocale, "%.1f", snr)} dB", color = SleepPalette.StageRem)
                }
                val ignoringBattery = remember(permissionCheckTick) {
                    BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
                }
                if (!ignoringBattery) {
                    OutlinedButton(
                        onClick = { context.startActivity(BatteryOptimizationHelper.buildRequestIgnoreBatteryIntent(context)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Cho phép chạy xuyên đêm (Tắt tối ưu pin)")
                    }
                    Text(BatteryOptimizationHelper.getManufacturerGuidance(), color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.labelSmall)
                } else {
                    Text("Đã cấp quyền chạy xuyên đêm an toàn.", color = SleepPalette.OptimalGreen, style = MaterialTheme.typography.labelSmall)
                }

                val canFullScreen = remember(permissionCheckTick) { AlarmPermissionHelper.canUseFullScreenIntent(context) }
                val notificationsEnabled = remember(permissionCheckTick) { AlarmPermissionHelper.areNotificationsEnabled(context) }
                if (!notificationsEnabled || !canFullScreen) {
                    OutlinedButton(
                        onClick = {
                            val intent = if (!notificationsEnabled) {
                                AlarmPermissionHelper.buildAppNotificationSettingsIntent(context)
                            } else {
                                AlarmPermissionHelper.buildManageFullScreenIntentSettingsIntent(context)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (!notificationsEnabled) "Bật thông báo báo thức" else "Bật hiển thị báo thức toàn màn hình")
                    }
                } else {
                    Text("Đã cấp quyền hiện màn hình báo thức toàn màn hình.", color = SleepPalette.OptimalGreen, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // 9. Local Backup v4 (JSON / AES-256-GCM)
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = SleepPalette.OptimalGreen)
                    Text("Sao lưu Cục bộ v4 (JSON / AES-256-GCM)", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Bao gồm phiên ngủ, epoch, âm thanh, cảm xúc, giấc mơ, thói quen, báo thức và tùy chọn (tương thích bản v3).",
                    color = SleepPalette.OnBackgroundMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("opensleep_backup.json") }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Xuất Backup")
                    }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json")) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nhập Backup")
                    }
                }
            }
        }
    }

    editingAlarm?.let { alarm ->
        AlarmEditDialog(
            initial = alarm,
            onSave = { updated ->
                onSaveCustomAlarm(updated)
                editingAlarm = null
            },
            onDismiss = { editingAlarm = null }
        )
    }

    if (showChronotypeQuiz) {
        ChronotypeQuizDialog(
            onSubmit = { answers ->
                onSubmitChronotypeQuiz(answers)
                showChronotypeQuiz = false
            },
            onDismiss = { showChronotypeQuiz = false }
        )
    }

    pendingExportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingExportUri = null },
            title = { Text("Mã hóa bản sao lưu (Tùy chọn)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nhập mật khẩu để mã hóa AES-256-GCM, hoặc để trống để xuất JSON thường:")
                    OutlinedTextField(
                        value = backupPassphraseInput,
                        onValueChange = { backupPassphraseInput = it },
                        label = { Text("Mật khẩu (tùy chọn)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val pw = backupPassphraseInput.takeIf { it.isNotBlank() }
                    pendingExportUri = null
                    onExportBackup(uri, pw)
                }) { Text("Xuất tệp") }
            },
            dismissButton = { TextButton(onClick = { pendingExportUri = null }) { Text("Hủy") } }
        )
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("Bản sao lưu đã mã hóa") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nhập mật khẩu để giải mã và khôi phục:")
                    OutlinedTextField(
                        value = backupPassphraseInput,
                        onValueChange = { backupPassphraseInput = it },
                        label = { Text("Mật khẩu giải mã") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = backupPassphraseInput.isNotBlank(),
                    onClick = {
                        val pw = backupPassphraseInput
                        pendingImportUri = null
                        onImportBackup(uri, pw)
                    }
                ) { Text("Khôi phục") }
            },
            dismissButton = { TextButton(onClick = { pendingImportUri = null }) { Text("Hủy") } }
        )
    }

    if (pickWeekdayWake) {
        val state = rememberTimePickerState(initialHour = prefs.weekdayWakeHour, initialMinute = prefs.weekdayWakeMinute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickWeekdayWake = false },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateWeekdayWakeTime(state.hour, state.minute)
                    pickWeekdayWake = false
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { pickWeekdayWake = false }) { Text("Hủy") } },
            text = { TimePicker(state = state) }
        )
    }

    if (pickWeekendWake) {
        val state = rememberTimePickerState(initialHour = prefs.weekendWakeHour, initialMinute = prefs.weekendWakeMinute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickWeekendWake = false },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateWeekendSchedule(true, state.hour, state.minute)
                    pickWeekendWake = false
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { pickWeekendWake = false }) { Text("Hủy") } },
            text = { TimePicker(state = state) }
        )
    }

    if (pickAnchorStart) {
        val state = rememberTimePickerState(initialHour = prefs.anchorStartHour, initialMinute = prefs.anchorStartMinute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickAnchorStart = false },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateAnchorSleep(true, state.hour, state.minute)
                    pickAnchorStart = false
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { pickAnchorStart = false }) { Text("Hủy") } },
            text = { TimePicker(state = state) }
        )
    }
}

@Composable
private fun GitHubUpdaterCard(
    uiState: SettingsUiState,
    context: Context,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onDownloadAndInstallUpdate: (Context) -> Unit,
    onCheckUpdates: () -> Unit
) {
    val prefs = uiState.preferences
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, SleepPalette.StageRem.copy(alpha = 0.28f))
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = SleepPalette.StageRem)
                    Column {
                        Text("Cập nhật GitHub Releases", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Phiên bản: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                Switch(checked = prefs.autoCheckUpdatesEnabled, onCheckedChange = onToggleAutoCheckUpdates)
            }

            uiState.updateInfo?.let { upd ->
                Surface(
                    color = SleepPalette.BackgroundCard,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (upd.isUpdateAvailable) "Có bản mới ${upd.latestTag}: ${upd.releaseTitle}" else "Đang ở bản mới nhất (${upd.latestTag})",
                            color = if (upd.isUpdateAvailable) SleepPalette.OptimalGreen else SleepPalette.OnBackground,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (upd.isUpdateAvailable && !upd.apkDownloadUrl.isNullOrBlank()) {
                            val dl = uiState.downloadState
                            if (dl is DownloadUpdateState.Progress) {
                                LinearProgressIndicator(progress = { dl.percent / 100f }, modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = "Đang tải ${dl.percent}% (${String.format(LocalLocale.current.platformLocale, "%.1f", dl.downloadedMb)} / ${String.format(LocalLocale.current.platformLocale, "%.1f", dl.totalMb)} MB)",
                                    color = SleepPalette.StageRem,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            } else {
                                Button(onClick = { onDownloadAndInstallUpdate(context) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Tải & Cài đặt ${upd.latestTag}")
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onCheckUpdates,
                enabled = !uiState.isCheckingUpdate,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (uiState.isCheckingUpdate) "Đang kiểm tra GitHub..." else "Kiểm tra bản cập nhật ngay")
            }
        }
    }
}

private fun formatRepeatDays(bitmask: Int): String {
    if (bitmask == 0) return "1 lần"
    val labels = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
    return labels.filterIndexed { idx, _ -> (bitmask and (1 shl idx)) != 0 }.joinToString(", ")
}
