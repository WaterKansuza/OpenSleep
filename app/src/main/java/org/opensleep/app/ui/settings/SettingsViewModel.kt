package org.opensleep.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.opensleep.app.core.util.AppUpdateChecker
import org.opensleep.app.core.util.AppUpdateInfo
import org.opensleep.app.core.util.DownloadUpdateState
import org.opensleep.app.core.util.LocalBackupManager
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.local.db.entity.UserSleepProfileEntity
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepInsightsEngine
import org.opensleep.app.service.alarm.SleepScheduleManager
import org.opensleep.app.service.tracking.SleepSensing
import javax.inject.Inject

private data class SettingsExtraState(
    val isCalibrating: Boolean = false,
    val lastCalibSnrDb: Float? = null,
    val statusMessage: String? = null,
    val isCheckingUpdate: Boolean = false,
    val updateInfo: AppUpdateInfo? = null,
    val downloadState: DownloadUpdateState? = null
)

data class SettingsUiState(
    val profile: UserSleepProfileEntity = UserSleepProfileEntity(),
    val preferences: UserPreferencesState = UserPreferencesState(),
    val alarms: List<AlarmConfigEntity> = emptyList(),
    val isUpdaterSupported: Boolean = false,
    val isCalibrating: Boolean = false,
    val lastCalibSnrDb: Float? = null,
    val statusMessage: String? = null,
    val isCheckingUpdate: Boolean = false,
    val updateInfo: AppUpdateInfo? = null,
    val downloadState: DownloadUpdateState? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val sleepRecordRepository: SleepRecordRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val sleepScheduleManager: SleepScheduleManager,
    private val sleepSensing: SleepSensing,
    private val backupManager: LocalBackupManager,
    private val appUpdateChecker: AppUpdateChecker,
    private val sleepInsightsEngine: SleepInsightsEngine
) : ViewModel() {

    private val extraState = MutableStateFlow(SettingsExtraState())

    val uiState: StateFlow<SettingsUiState> = combine(
        sleepRecordRepository.observeProfile(),
        userPreferencesRepository.preferencesFlow,
        sleepScheduleManager.observeAlarms(),
        extraState
    ) { profile, prefs, alarms, extra ->
        SettingsUiState(
            profile = profile,
            preferences = prefs,
            alarms = alarms,
            isUpdaterSupported = appUpdateChecker.isSupported,
            isCalibrating = extra.isCalibrating,
            lastCalibSnrDb = extra.lastCalibSnrDb,
            statusMessage = extra.statusMessage,
            isCheckingUpdate = extra.isCheckingUpdate,
            updateInfo = extra.updateInfo,
            downloadState = extra.downloadState
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun updateWeekdayWakeTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setWeekdayWakeTime(hour, minute)
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun updateWeekendSchedule(enabled: Boolean, hour: Int? = null, minute: Int? = null) {
        viewModelScope.launch {
            userPreferencesRepository.setWeekendSchedule(enabled, hour, minute)
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun toggleRestDay(dayIndex: Int) {
        viewModelScope.launch {
            val currentMask = uiState.value.preferences.restDaysBitmask
            val updated = currentMask xor (1 shl dayIndex)
            userPreferencesRepository.setRestDaysBitmask(updated)
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun setOptionalCheckInEnabled(enabled: Boolean) {
        viewModelScope.launch { userPreferencesRepository.setOptionalCheckInEnabled(enabled) }
    }

    fun setFontKey(fontKey: String) {
        viewModelScope.launch { userPreferencesRepository.setFontKey(fontKey) }
    }

    fun setSoundClassificationEnabled(enabled: Boolean) {
        viewModelScope.launch { userPreferencesRepository.setSoundClassificationEnabled(enabled) }
    }

    fun setSoundRetentionDays(days: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setSoundRetentionDays(days)
            if (days > 0) {
                val deleted = sleepRecordRepository.pruneOldSoundEvents(days)
                if (deleted > 0) {
                    extraState.update { it.copy(statusMessage = "Pruned $deleted old sound events (>$days d).") }
                }
            }
        }
    }

    fun setBedtimeReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setBedtimeReminderEnabled(enabled)
            sleepScheduleManager.syncBedtimeReminder()
        }
    }

    fun setWindDownLeadMinutes(minutes: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setWindDownLeadMinutes(minutes)
            sleepScheduleManager.syncBedtimeReminder()
        }
    }

    fun setCaffeineReminder(enabled: Boolean, cutoffHours: Int? = null) {
        viewModelScope.launch {
            userPreferencesRepository.setCaffeineReminder(enabled, cutoffHours)
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun setAnchorSleep(enabled: Boolean, hour: Int? = null, minute: Int? = null) {
        viewModelScope.launch {
            userPreferencesRepository.setAnchorSleep(enabled, hour, minute)
        }
    }

    fun setChronotypeMode(mode: String) {
        viewModelScope.launch {
            userPreferencesRepository.setChronotypeMode(mode)
        }
    }

    fun submitChronotypeQuiz(answers: List<Int>) {
        viewModelScope.launch {
            val result = sleepInsightsEngine.scoreChronotypeQuiz(answers)
            val totalScore = answers.sumOf { it.coerceIn(0, 3) }
            userPreferencesRepository.setChronotypeQuizResult(result.name, totalScore)
            extraState.update { it.copy(statusMessage = "Chronotype: ${result.name}") }
        }
    }

    fun setSonarExperimentalEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.setSonarExperimentalEnabled(enabled)
        }
    }

    fun setPowerNapDuration(minutes: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setPowerNapDuration(minutes)
        }
    }

    fun setAlarmRingtone(uri: String?, title: String?) {
        viewModelScope.launch {
            userPreferencesRepository.setAlarmRingtone(uri, title)
        }
    }

    fun setAutoCheckUpdatesEnabled(enabled: Boolean) {
        viewModelScope.launch { userPreferencesRepository.setAutoCheckUpdatesEnabled(enabled) }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (!appUpdateChecker.isSupported) return
        viewModelScope.launch {
            if (extraState.value.isCheckingUpdate) return@launch
            extraState.update { it.copy(isCheckingUpdate = true) }
            val result = appUpdateChecker.checkLatestRelease()
            result.fold(
                onSuccess = { info ->
                    extraState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateInfo = info,
                            statusMessage = if (silent) it.statusMessage else {
                                if (info.isUpdateAvailable) {
                                    "New release ${info.latestTag} on GitHub!"
                                } else {
                                    "Up to date (${info.currentVersion})."
                                }
                            }
                        )
                    }
                },
                onFailure = { err ->
                    extraState.update {
                        it.copy(
                            isCheckingUpdate = false,
                            statusMessage = if (silent) it.statusMessage else "Update check failed: ${err.message}"
                        )
                    }
                }
            )
        }
    }

    fun dismissUpdateBanner() {
        viewModelScope.launch {
            val tag = extraState.value.updateInfo?.latestTag
            userPreferencesRepository.setDismissedUpdateTag(tag)
        }
    }

    fun downloadAndInstallUpdate(context: Context) {
        if (!appUpdateChecker.isSupported) return
        val info = extraState.value.updateInfo ?: return
        val apkUrl = info.apkDownloadUrl
        if (apkUrl.isNullOrBlank()) {
            extraState.update { it.copy(statusMessage = "Release ${info.latestTag} has no .apk asset.") }
            return
        }
        if (!appUpdateChecker.canRequestPackageInstalls()) {
            context.startActivity(appUpdateChecker.buildUnknownSourcePermissionIntent())
            extraState.update {
                it.copy(statusMessage = "Please enable 'Install unknown apps' for OpenSleep and retry.")
            }
            return
        }
        viewModelScope.launch {
            appUpdateChecker.downloadApk(apkUrl, info.latestTag).collect { state ->
                extraState.update { it.copy(downloadState = state) }
                if (state is DownloadUpdateState.ReadyToInstall) {
                    runCatching {
                        context.startActivity(appUpdateChecker.buildInstallApkIntent(state.apkFile))
                    }.onFailure { err ->
                        extraState.update { it.copy(statusMessage = "Unable to open APK installer: ${err.message}") }
                    }
                } else if (state is DownloadUpdateState.Error) {
                    extraState.update { it.copy(statusMessage = state.message) }
                }
            }
        }
    }

    fun updateTargetSleepNeed(minutes: Int) {
        viewModelScope.launch {
            sleepRecordRepository.updateTargetSleepNeed(minutes)
        }
    }

    fun toggleAutoCalibrate(enabled: Boolean) {
        viewModelScope.launch {
            sleepRecordRepository.toggleAutoCalibrate(enabled)
        }
    }

    fun saveCustomAlarm(alarm: AlarmConfigEntity) {
        viewModelScope.launch {
            sleepScheduleManager.saveCustomAlarm(alarm)
        }
    }

    fun toggleAlarm(alarm: AlarmConfigEntity, enabled: Boolean) {
        viewModelScope.launch {
            sleepScheduleManager.toggleAlarm(alarm, enabled)
        }
    }

    fun deleteAlarm(alarm: AlarmConfigEntity) {
        viewModelScope.launch {
            sleepScheduleManager.deleteAlarm(alarm)
        }
    }

    fun runSonarCalibration() {
        viewModelScope.launch {
            extraState.update { it.copy(isCalibrating = true) }
            val (supported, snr) = sleepSensing.runHardwareCalibration()
            val msg = if (supported) {
                "Sonar 18.75 kHz SNR OK (${String.format("%.1f", snr)} dB)"
            } else {
                "Hardware >18kHz limited (${String.format("%.1f", snr)} dB); using Passive Mode."
            }
            extraState.update {
                it.copy(
                    isCalibrating = false,
                    lastCalibSnrDb = snr,
                    statusMessage = msg
                )
            }
        }
    }

    fun exportBackup(uri: Uri, passphrase: String? = null) {
        viewModelScope.launch {
            val res = backupManager.exportToUri(uri, passphrase)
            val msg = res.fold(
                onSuccess = {
                    val encLabel = if (!passphrase.isNullOrBlank()) " (AES-256-GCM)" else ""
                    "Exported $it sessions (v4 JSON$encLabel)."
                },
                onFailure = { "Export failed: ${it.message}" }
            )
            extraState.update { it.copy(statusMessage = msg) }
        }
    }

    suspend fun isBackupEncrypted(uri: Uri): Boolean = backupManager.isEncryptedBackup(uri)

    fun importBackup(uri: Uri, passphrase: String? = null) {
        viewModelScope.launch {
            val res = backupManager.importFromUri(uri, passphrase)
            val msg = res.fold(
                onSuccess = { "Imported $it sleep sessions." },
                onFailure = { "Import failed: ${it.message}" }
            )
            extraState.update { it.copy(statusMessage = msg) }
        }
    }

    fun clearMessage() {
        extraState.update { it.copy(statusMessage = null) }
    }
}
