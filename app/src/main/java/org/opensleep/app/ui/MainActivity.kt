package org.opensleep.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dagger.hilt.android.AndroidEntryPoint
import org.opensleep.app.BuildConfig
import org.opensleep.app.R
import org.opensleep.app.service.alarm.AlarmContract
import org.opensleep.app.service.alarm.AlarmRingingService
import org.opensleep.app.service.alarm.AlarmRingingState
import org.opensleep.app.ui.alarm.AlarmRingingActivity
import org.opensleep.app.ui.dashboard.TodayScreen
import org.opensleep.app.ui.dashboard.TodayViewModel
import org.opensleep.app.ui.history.HistoryDetailRoute
import org.opensleep.app.ui.history.HistoryViewModel
import org.opensleep.app.ui.settings.SettingsAndAlarmScreen
import org.opensleep.app.ui.settings.SettingsViewModel
import org.opensleep.app.ui.theme.OpenSleepTheme
import org.opensleep.app.ui.theme.SleepPalette
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var alarmRingingState: AlarmRingingState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenSleepRootHost(alarmRingingState = alarmRingingState)
        }
    }
}

private enum class AppTab(val labelRes: Int) {
    TODAY(R.string.tab_today),
    HISTORY(R.string.tab_history),
    SETTINGS(R.string.tab_settings)
}

@Composable
fun OpenSleepRootHost(alarmRingingState: AlarmRingingState) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var currentTab by remember { mutableStateOf(AppTab.TODAY) }
    var onResumeTick by remember { mutableIntStateOf(0) }

    val todayVm: TodayViewModel = hiltViewModel()
    val historyVm: HistoryViewModel = hiltViewModel()
    val settingsVm: SettingsViewModel = hiltViewModel()

    val todayState by todayVm.uiState.collectAsState()
    val historyState by historyVm.uiState.collectAsState()
    val settingsState by settingsVm.uiState.collectAsState()
    val ringingState by alarmRingingState.state.collectAsState()

    fun launchAlarmRingingIfActive() {
        val current = alarmRingingState.state.value
        if (current.isRinging) {
            val intent = Intent(context, AlarmRingingActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(AlarmContract.EXTRA_ALARM_ID, current.alarmId)
                putExtra(AlarmRingingService.EXTRA_ALARM_LABEL, current.label)
            }
            runCatching { context.startActivity(intent) }
                .onFailure { Log.w("MainActivity", "Failed to launch AlarmRingingActivity", it) }
        }
    }

    LaunchedEffect(ringingState.isRinging) {
        if (ringingState.isRinging) {
            launchAlarmRingingIfActive()
        }
    }

    // Contextual permission launcher: only invoked when user starts tracking or enables notifications/alarms
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val contextualPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        pendingPermissionAction?.invoke()
        pendingPermissionAction = null
    }

    fun runWithContextualPermissions(permissions: List<String>, onReady: () -> Unit) {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            onReady()
        } else {
            pendingPermissionAction = onReady
            contextualPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    fun sleepTrackingPermissions(): List<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun notificationPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    var didRunStartupUpdateCheck by remember { mutableStateOf(false) }
    LaunchedEffect(settingsState.preferences.autoCheckUpdatesEnabled, settingsState.isUpdaterSupported) {
        if (BuildConfig.ENABLE_SELF_UPDATER &&
            settingsState.isUpdaterSupported &&
            !didRunStartupUpdateCheck &&
            settingsState.preferences.autoCheckUpdatesEnabled
        ) {
            didRunStartupUpdateCheck = true
            settingsVm.checkForUpdates(silent = true)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onResumeTick++
                todayVm.refreshTodayIfNeeded()
                historyVm.refreshTodayIfNeeded()
                launchAlarmRingingIfActive()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val visibleUpdateBanner = if (BuildConfig.ENABLE_SELF_UPDATER && settingsState.isUpdaterSupported) {
        settingsState.updateInfo?.takeIf { info ->
            info.isUpdateAvailable && info.latestTag != settingsState.preferences.dismissedUpdateTag
        }
    } else null

    OpenSleepTheme(fontKey = settingsState.preferences.fontKey) {
        Scaffold(
            containerColor = SleepPalette.BackgroundDark,
            bottomBar = {
                if (!todayState.tracking.isTracking) {
                    NavigationBar(containerColor = SleepPalette.SurfaceCard) {
                        NavigationBarItem(
                            selected = currentTab == AppTab.TODAY,
                            onClick = {
                                todayVm.refreshTodayIfNeeded()
                                currentTab = AppTab.TODAY
                            },
                            icon = { Icon(Icons.Rounded.Bedtime, contentDescription = null) },
                            label = { Text(stringResource(AppTab.TODAY.labelRes)) }
                        )
                        NavigationBarItem(
                            selected = currentTab == AppTab.HISTORY,
                            onClick = {
                                historyVm.refreshTodayIfNeeded()
                                currentTab = AppTab.HISTORY
                            },
                            icon = { Icon(Icons.Rounded.BarChart, contentDescription = null) },
                            label = { Text(stringResource(AppTab.HISTORY.labelRes)) }
                        )
                        NavigationBarItem(
                            selected = currentTab == AppTab.SETTINGS,
                            onClick = { currentTab = AppTab.SETTINGS },
                            icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            label = { Text(stringResource(AppTab.SETTINGS.labelRes)) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            val mod = Modifier.padding(innerPadding)
            when (currentTab) {
                AppTab.TODAY -> TodayScreen(
                    uiState = todayState,
                    liveWaveFlow = todayVm.liveWaveFlow,
                    onSelectSleepMode = todayVm::selectSleepMode,
                    onUpdateBedtime = todayVm::updateCustomBedtime,
                    onResetBedtime = todayVm::resetBedtimeToRecommended,
                    onUpdateWakeTime = todayVm::updateActiveWakeTime,
                    onToggleSmartWake = todayVm::setSmartWakeEnabled,
                    onUpdateWorkNight = todayVm::setWorkNight,
                    onStartSleep = {
                        runWithContextualPermissions(sleepTrackingPermissions()) {
                            todayVm.startSelectedSleep()
                        }
                    },
                    onStopTracking = todayVm::stopTracking,
                    onStartPowerNap = {
                        runWithContextualPermissions(sleepTrackingPermissions()) {
                            todayVm.startQuickPowerNap()
                        }
                    },
                    onQuickFeeling = todayVm::submitQuickFeeling,
                    onSubmitCheckIn = todayVm::submitMorningCheckIn,
                    onDismissCheckIn = todayVm::dismissMorningCheckIn,
                    availableUpdate = visibleUpdateBanner,
                    onOpenUpdateSettings = { currentTab = AppTab.SETTINGS },
                    onDismissUpdate = settingsVm::dismissUpdateBanner,
                    permissionCheckTick = onResumeTick,
                    modifier = mod
                )
                AppTab.HISTORY -> HistoryDetailRoute(
                    uiState = historyState,
                    onSelectDay = historyVm::selectDay,
                    onLogManualSleep = historyVm::logManualSleepForSelectedDay,
                    onDeleteSession = historyVm::deleteSession,
                    onSelectReportRange = historyVm::selectReportRange,
                    onSetCustomReportBounds = historyVm::setCustomReportBounds,
                    onUpdateDreamSearch = historyVm::updateDreamSearchQuery,
                    onDismissWarning = historyVm::dismissWarning,
                    onExportCsv = historyVm::exportCurrentReportCsv,
                    onExportPdf = historyVm::exportCurrentReportPdf,
                    onClearExportMessage = historyVm::clearExportMessage,
                    modifier = mod
                )
                AppTab.SETTINGS -> SettingsAndAlarmScreen(
                    uiState = settingsState,
                    onUpdateWeekdayWakeTime = settingsVm::updateWeekdayWakeTime,
                    onUpdateWeekendSchedule = settingsVm::updateWeekendSchedule,
                    onToggleRestDay = settingsVm::toggleRestDay,
                    onToggleOptionalCheckIn = settingsVm::setOptionalCheckInEnabled,
                    onToggleBedtimeReminder = { enabled ->
                        if (enabled) {
                            runWithContextualPermissions(notificationPermissions()) {
                                settingsVm.setBedtimeReminderEnabled(true)
                            }
                        } else {
                            settingsVm.setBedtimeReminderEnabled(false)
                        }
                    },
                    onSelectWindDownLead = settingsVm::setWindDownLeadMinutes,
                    onToggleCaffeineReminder = { enabled, hours ->
                        if (enabled) {
                            runWithContextualPermissions(notificationPermissions()) {
                                settingsVm.setCaffeineReminder(true, hours)
                            }
                        } else {
                            settingsVm.setCaffeineReminder(false, hours)
                        }
                    },
                    onUpdateAnchorSleep = settingsVm::setAnchorSleep,
                    onSelectChronotypeMode = settingsVm::setChronotypeMode,
                    onSubmitChronotypeQuiz = settingsVm::submitChronotypeQuiz,
                    onToggleSoundClassification = settingsVm::setSoundClassificationEnabled,
                    onSelectSoundRetentionDays = settingsVm::setSoundRetentionDays,
                    onToggleSonarExperimental = settingsVm::setSonarExperimentalEnabled,
                    onSelectFontKey = settingsVm::setFontKey,
                    onUpdateSleepNeed = settingsVm::updateTargetSleepNeed,
                    onToggleAutoCalibrate = settingsVm::toggleAutoCalibrate,
                    onSetPowerNapDuration = settingsVm::setPowerNapDuration,
                    onSetAlarmRingtone = settingsVm::setAlarmRingtone,
                    onSaveCustomAlarm = { alarm ->
                        runWithContextualPermissions(notificationPermissions()) {
                            settingsVm.saveCustomAlarm(alarm)
                        }
                    },
                    onToggleAlarm = { alarm, enabled ->
                        if (enabled) {
                            runWithContextualPermissions(notificationPermissions()) {
                                settingsVm.toggleAlarm(alarm, true)
                            }
                        } else {
                            settingsVm.toggleAlarm(alarm, false)
                        }
                    },
                    onDeleteAlarm = settingsVm::deleteAlarm,
                    onRunCalibration = {
                        runWithContextualPermissions(listOf(Manifest.permission.RECORD_AUDIO)) {
                            settingsVm.runSonarCalibration()
                        }
                    },
                    onCheckUpdates = { settingsVm.checkForUpdates(silent = false) },
                    onDownloadAndInstallUpdate = settingsVm::downloadAndInstallUpdate,
                    onToggleAutoCheckUpdates = settingsVm::setAutoCheckUpdatesEnabled,
                    onExportBackup = settingsVm::exportBackup,
                    onImportBackup = settingsVm::importBackup,
                    onCheckBackupEncrypted = settingsVm::isBackupEncrypted,
                    onClearMessage = settingsVm::clearMessage,
                    permissionCheckTick = onResumeTick,
                    modifier = mod
                )
            }
        }
    }
}
