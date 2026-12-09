package org.opensleep.app.ui.dashboard

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepDebtEngine
import org.opensleep.app.domain.engine.SleepInsightsEngine
import org.opensleep.app.domain.model.BedtimeRecommendation
import org.opensleep.app.domain.model.ChronotypeAssessment
import org.opensleep.app.domain.model.SleepDebtAnalysis
import org.opensleep.app.domain.model.TodayEnergyScore
import org.opensleep.app.service.alarm.AlarmRingingService
import org.opensleep.app.service.alarm.AlarmRingingState
import org.opensleep.app.service.alarm.SleepScheduleManager
import org.opensleep.app.service.tracking.NightTimeService
import org.opensleep.app.service.tracking.NightTrackingController
import org.opensleep.app.service.tracking.SleepSensing
import org.opensleep.app.service.tracking.TrackingUiState
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

enum class TodaySleepModeOption {
    ALARM,
    NO_ALARM,
    NAP
}

data class TodayUiState(
    val analysis: SleepDebtAnalysis? = null,
    val recommendation: BedtimeRecommendation? = null,
    val energyScore: TodayEnergyScore? = null,
    val chronotype: ChronotypeAssessment? = null,
    val selectedSleepMode: TodaySleepModeOption = TodaySleepModeOption.ALARM,
    val smartWakeEnabled: Boolean = true,
    val effectiveSmartWindowMin: Int = 30,
    val optionalCheckInEnabled: Boolean = false,
    val powerNapDurationMin: Int = 20,
    val workNightEnabled: Boolean = false,
    val workNightEndHour: Int = 2,
    val workNightEndMinute: Int = 0,
    val tracking: TrackingUiState = TrackingUiState(),
    val availableNotes: List<SleepNoteEntity> = emptyList(),
    val pendingCheckInSessionId: Long? = null
)

@HiltViewModel
class TodayViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val sleepRecordRepository: SleepRecordRepository,
    private val sleepDebtEngine: SleepDebtEngine,
    private val sleepInsightsEngine: SleepInsightsEngine,
    private val sleepScheduleManager: SleepScheduleManager,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val nightTrackingController: NightTrackingController,
    private val alarmRingingState: AlarmRingingState,
    sleepSensing: SleepSensing
) : ViewModel() {

    private val todayEpochFlow = MutableStateFlow(LocalDate.now().toEpochDay())
    private val selectedModeFlow = MutableStateFlow(TodaySleepModeOption.ALARM)

    val liveWaveFlow: SharedFlow<Float> = sleepSensing.liveWaveFlow

    fun refreshTodayIfNeeded() {
        val nowEpoch = LocalDate.now().toEpochDay()
        if (todayEpochFlow.value != nowEpoch) {
            todayEpochFlow.value = nowEpoch
        }
    }

    init {
        viewModelScope.launch {
            val prefs = userPreferencesRepository.getSnapshot()
            selectedModeFlow.value = if (prefs.defaultUseAlarm) {
                TodaySleepModeOption.ALARM
            } else {
                TodaySleepModeOption.NO_ALARM
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<TodayUiState> = todayEpochFlow.flatMapLatest { todayEpoch ->
        combine(
            sleepRecordRepository.observeDebtAnalysis(todayEpoch),
            sleepRecordRepository.observeRecentRealSessions(todayEpoch - 21, todayEpoch),
            userPreferencesRepository.preferencesFlow,
            nightTrackingController.state,
            selectedModeFlow,
            sleepRecordRepository.observeAllNotes(),
            sleepRecordRepository.observeMoodsInRange(todayEpoch - 1, todayEpoch)
        ) { array ->
            val analysis = array[0] as SleepDebtAnalysis
            @Suppress("UNCHECKED_CAST")
            val sessions = array[1] as List<SleepSessionEntity>
            val prefs = array[2] as UserPreferencesState
            val tracking = array[3] as TrackingUiState
            val mode = array[4] as TodaySleepModeOption
            @Suppress("UNCHECKED_CAST")
            val notes = array[5] as List<SleepNoteEntity>
            @Suppress("UNCHECKED_CAST")
            val moods = array[6] as List<MoodEntryEntity>

            val recommendation = sleepScheduleManager.computeRecommendation(
                prefs = prefs,
                personalSleepNeedMinutes = analysis.activeSleepNeedMinutes,
                recentSessions = sessions,
                estimatedDebtMinutes = analysis.cumulativeDebtMinutes,
                today = LocalDate.ofEpochDay(todayEpoch),
                debtStatusLevel = analysis.statusLevel,
                typicalWakeMinutesOfDay = analysis.typicalWakeMinutesOfDay
            )
            val effWindow = sleepDebtEngine.computeDebtAwareSmartWindow(
                baseWindowMinutes = if (prefs.smartWakeEnabled) 30 else 0,
                debtAwareOverride = true,
                cumulativeDebtMinutes = analysis.cumulativeDebtMinutes
            )
            val nowTime = LocalTime.now()
            val latestMoodScore = moods.maxByOrNull { it.createdAtMs }?.morningEnergyScore
            val energyScore = sleepDebtEngine.computeTodayEnergyScore(
                analysis = analysis,
                currentMinutesOfDay = nowTime.hour * 60 + nowTime.minute,
                latestMorningEnergyScore = latestMoodScore
            )
            val chronotype = sleepInsightsEngine.resolveChronotypeAssessment(
                prefs = prefs,
                sessions14d = sessions,
                personalSleepNeedMinutes = analysis.activeSleepNeedMinutes
            )

            TodayUiState(
                analysis = analysis,
                recommendation = recommendation,
                energyScore = energyScore,
                chronotype = chronotype,
                selectedSleepMode = mode,
                smartWakeEnabled = prefs.smartWakeEnabled,
                effectiveSmartWindowMin = effWindow,
                optionalCheckInEnabled = prefs.optionalCheckInEnabled,
                powerNapDurationMin = prefs.powerNapDurationMinutes,
                workNightEnabled = prefs.workNightEnabled,
                workNightEndHour = prefs.workNightEndHour,
                workNightEndMinute = prefs.workNightEndMinute,
                tracking = tracking,
                availableNotes = notes,
                pendingCheckInSessionId = tracking.pendingCheckInSessionId
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState())

    fun selectSleepMode(option: TodaySleepModeOption) {
        selectedModeFlow.value = option
        if (option != TodaySleepModeOption.NAP) {
            viewModelScope.launch {
                userPreferencesRepository.setDefaultSleepMode(
                    useAlarm = option == TodaySleepModeOption.ALARM,
                    smartWakeEnabled = uiState.value.smartWakeEnabled
                )
            }
        }
    }

    fun updateActiveWakeTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            val isRestSchedule = uiState.value.recommendation?.isWeekendScheduleApplied == true
            if (isRestSchedule) {
                userPreferencesRepository.setWeekendSchedule(true, hour, minute)
            } else {
                userPreferencesRepository.setWeekdayWakeTime(hour, minute)
            }
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun updateCustomBedtime(hour: Int, minute: Int) {
        viewModelScope.launch {
            userPreferencesRepository.setCustomBedtime(hour, minute)
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun resetBedtimeToRecommended() {
        viewModelScope.launch {
            userPreferencesRepository.clearCustomBedtime()
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun setSmartWakeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val useAlarm = selectedModeFlow.value == TodaySleepModeOption.ALARM
            userPreferencesRepository.setDefaultSleepMode(useAlarm, enabled)
        }
    }

    fun setWorkNight(enabled: Boolean, endHour: Int? = null, endMinute: Int? = null) {
        viewModelScope.launch {
            userPreferencesRepository.setWorkNight(enabled, endHour, endMinute)
            sleepScheduleManager.syncBedtimeReminder()
            sleepScheduleManager.syncCaffeineCutoffReminder()
        }
    }

    fun startSelectedSleep() {
        when (selectedModeFlow.value) {
            TodaySleepModeOption.NAP -> startPowerNap()
            TodaySleepModeOption.ALARM -> startNightSleep(useAlarm = true)
            TodaySleepModeOption.NO_ALARM -> startNightSleep(useAlarm = false)
        }
    }

    private fun startNightSleep(useAlarm: Boolean) {
        viewModelScope.launch {
            val rec = uiState.value.recommendation
            val wakeMin = rec?.targetWakeMinutesOfDay ?: (6 * 60 + 45)
            val wakeHour = wakeMin / 60
            val wakeMinute = wakeMin % 60
            val smartOn = uiState.value.smartWakeEnabled

            val wakeMode = if (useAlarm) WakeMode.HARD_ALARM else WakeMode.NATURAL_NO_ALARM
            if (useAlarm) {
                val alarmId = sleepScheduleManager.scheduleNightAlarm(
                    wakeHour = wakeHour,
                    wakeMinute = wakeMinute,
                    smartWakeEnabled = smartOn
                )
                nightTrackingController.setActiveAlarmId(alarmId)
            }

            val intent = Intent(context, NightTimeService::class.java).apply {
                action = NightTimeService.ACTION_START_TRACKING
                putExtra(NightTimeService.EXTRA_SESSION_TYPE, SessionType.NIGHT.name)
                putExtra(NightTimeService.EXTRA_WAKE_MODE, wakeMode.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    fun startPowerNap() {
        val napDuration = uiState.value.powerNapDurationMin
        val intent = Intent(context, NightTimeService::class.java).apply {
            action = NightTimeService.ACTION_START_TRACKING
            putExtra(NightTimeService.EXTRA_SESSION_TYPE, SessionType.NAP.name)
            putExtra(NightTimeService.EXTRA_WAKE_MODE, WakeMode.HARD_ALARM.name)
            putExtra(NightTimeService.EXTRA_NAP_DURATION_MIN, napDuration)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun startQuickPowerNap() {
        startPowerNap()
    }

    fun stopTracking() {
        if (alarmRingingState.state.value.isRinging) {
            val dismissIntent = Intent(context, AlarmRingingService::class.java).apply {
                action = AlarmRingingService.ACTION_DISMISS
            }
            runCatching { context.startService(dismissIntent) }
            return
        }
        val intent = Intent(context, NightTimeService::class.java).apply {
            action = NightTimeService.ACTION_STOP_TRACKING
        }
        runCatching { context.startService(intent) }
    }

    fun submitQuickFeeling(sessionId: Long, energyScore: Int) {
        viewModelScope.launch {
            sleepRecordRepository.submitQuickFeeling(sessionId, energyScore)
            nightTrackingController.clearPendingCheckIn()
        }
    }

    fun submitMorningCheckIn(
        sessionId: Long,
        energyScore: Int,
        selectedNoteIds: Set<Long>,
        dreamContent: String
    ) {
        viewModelScope.launch {
            sleepRecordRepository.submitMorningCheckIn(
                sessionId = sessionId,
                energyScore = energyScore,
                selectedNoteIds = selectedNoteIds,
                dreamContent = dreamContent
            )
            nightTrackingController.clearPendingCheckIn()
        }
    }

    fun dismissMorningCheckIn() {
        nightTrackingController.clearPendingCheckIn()
    }
}
