package org.opensleep.app.ui.history

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.opensleep.app.core.util.SleepReportExporter
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.DailySleepDebtSnapshotEntity
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.domain.engine.SleepInsightsEngine
import org.opensleep.app.domain.model.SleepHealthReport
import org.opensleep.app.domain.model.SleepHealthWarning
import org.opensleep.app.domain.model.SleepQualityMetrics
import java.time.LocalDate
import javax.inject.Inject

enum class ReportRangeOption {
    LAST_7_DAYS,
    LAST_30_DAYS,
    CUSTOM
}

data class HistoryUiState(
    val daysStrip: List<DaySleepStripItem> = emptyList(),
    val selectedEpochDay: Long = LocalDate.now().toEpochDay(),
    val selectedSession: SleepSessionEntity? = null,
    val selectedSessionIsDemo: Boolean = false,
    val selectedQualityMetrics: SleepQualityMetrics? = null,
    val selectedEpochs: List<SleepEpochEntity> = emptyList(),
    val selectedSoundEvents: List<SoundEventEntity> = emptyList(),
    val debtSnapshots14Days: List<DailySleepDebtSnapshotEntity> = emptyList(),
    val reportRange: ReportRangeOption = ReportRangeOption.LAST_7_DAYS,
    val customStartEpochDay: Long = LocalDate.now().minusDays(13).toEpochDay(),
    val customEndEpochDay: Long = LocalDate.now().toEpochDay(),
    val healthReport: SleepHealthReport? = null,
    val warnings: List<SleepHealthWarning> = emptyList(),
    val exportStatusMessage: String? = null
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val sleepRecordRepository: SleepRecordRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val insightsEngine: SleepInsightsEngine,
    private val reportExporter: SleepReportExporter
) : ViewModel() {

    private val todayEpochFlow = MutableStateFlow(LocalDate.now().toEpochDay())
    private val selectedDayFlow = MutableStateFlow(todayEpochFlow.value)
    private val reportRangeFlow = MutableStateFlow(ReportRangeOption.LAST_7_DAYS)
    private val customBoundsFlow = MutableStateFlow(
        (todayEpochFlow.value - 13) to todayEpochFlow.value
    )
    private val exportStatusFlow = MutableStateFlow<String?>(null)

    fun refreshTodayIfNeeded() {
        val nowEpoch = LocalDate.now().toEpochDay()
        if (todayEpochFlow.value != nowEpoch) {
            val wasFollowingToday = selectedDayFlow.value == todayEpochFlow.value
            todayEpochFlow.value = nowEpoch
            if (wasFollowingToday) {
                selectedDayFlow.value = nowEpoch
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val detailFlow = selectedDayFlow.flatMapLatest { day ->
        sleepRecordRepository.observeSessionsInRange(day, day).map { sessions ->
            val mainSession = sessions.firstOrNull { it.sessionType == SessionType.NIGHT && !it.isIncomplete }
                ?: sessions.firstOrNull { !it.isIncomplete }
            if (mainSession == null) {
                Triple(null, emptyList<SleepEpochEntity>(), emptyList<SoundEventEntity>())
            } else {
                val epochs = sleepRecordRepository.getEpochsForSession(mainSession.id)
                val sounds = sleepRecordRepository.getSoundEventsForSession(mainSession.id)
                Triple(mainSession, epochs, sounds)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<HistoryUiState> = todayEpochFlow.flatMapLatest { todayEpoch ->
        combine(
            sleepRecordRepository.observeSessionsInRange(todayEpoch - 89, todayEpoch),
            sleepRecordRepository.observeProfile(),
            sleepRecordRepository.observeLast14DaysSnapshots(todayEpoch),
            userPreferencesRepository.preferencesFlow,
            selectedDayFlow,
            detailFlow,
            reportRangeFlow,
            customBoundsFlow,
            exportStatusFlow
        ) { array ->
            @Suppress("UNCHECKED_CAST")
            val sessions90 = array[0] as List<SleepSessionEntity>
            val profile = array[1] as org.opensleep.app.data.local.db.entity.UserSleepProfileEntity
            @Suppress("UNCHECKED_CAST")
            val snapshots = array[2] as List<DailySleepDebtSnapshotEntity>
            val prefs = array[3] as org.opensleep.app.data.repository.UserPreferencesState
            val selDay = array[4] as Long
            @Suppress("UNCHECKED_CAST")
            val detail = array[5] as Triple<SleepSessionEntity?, List<SleepEpochEntity>, List<SoundEventEntity>>
            val rangeOption = array[6] as ReportRangeOption
            @Suppress("UNCHECKED_CAST")
            val customBounds = array[7] as Pair<Long, Long>
            val exportMsg = array[8] as String?

            val targetNeed = sleepRecordRepository.resolveActiveSleepNeedMinutes(profile)

            val sessionsByDay = sessions90
                .filter { !it.isIncomplete && it.referenceDateEpochDay in (todayEpoch - 13)..todayEpoch }
                .groupBy { it.referenceDateEpochDay }

            val strip = ((todayEpoch - 13)..todayEpoch).map { day ->
                val daySessions = sessionsByDay[day].orEmpty()
                val totalMin = daySessions.sumOf { (it.sleepDurationMs / 60_000L).toInt() }
                val hasDemo = daySessions.any { it.isDemo }
                DaySleepStripItem(
                    epochDay = day,
                    date = LocalDate.ofEpochDay(day),
                    totalSleepMinutes = totalMin,
                    targetNeedMinutes = targetNeed,
                    isDemoData = hasDemo
                )
            }

            val selectedSession = detail.first
            val selectedIsDemo = selectedSession?.isDemo == true
            val qualityMetrics = selectedSession?.let {
                insightsEngine.computeNightMetrics(it, detail.second)
            }

            val (reportStart, reportEnd, rangeLabel) = when (rangeOption) {
                ReportRangeOption.LAST_7_DAYS ->
                    Triple(todayEpoch - 6, todayEpoch, "7 ngày gần nhất")
                ReportRangeOption.LAST_30_DAYS ->
                    Triple(todayEpoch - 29, todayEpoch, "30 ngày gần nhất")
                ReportRangeOption.CUSTOM -> {
                    val s = minOf(customBounds.first, customBounds.second)
                    val e = maxOf(customBounds.first, customBounds.second)
                    Triple(s, e, "${LocalDate.ofEpochDay(s)} → ${LocalDate.ofEpochDay(e)}")
                }
            }

            val latestDebt = snapshots.lastOrNull()?.cumulativeDebtMinutes ?: 0
            val sessions7d = sessions90.filter {
                it.referenceDateEpochDay in (todayEpoch - 6)..todayEpoch
            }
            val moods7d = sleepRecordRepository.getMoodsInRange(todayEpoch - 6, todayEpoch)
            val soundMap7d = sleepRecordRepository.getSoundEventsBySession(
                sessions7d.filter { !it.isDemo && !it.isIncomplete }.map { it.id }
            )

            val periodInsights = insightsEngine.buildPeriodInsights(
                sessions90 = sessions90,
                moods7d = moods7d,
                soundEventsBySession7d = soundMap7d,
                reportStartEpochDay = reportStart,
                reportEndEpochDay = reportEnd,
                reportRangeLabel = rangeLabel,
                todayEpochDay = todayEpoch,
                targetSleepMinutes = targetNeed,
                latestEstimatedDebtMinutes = latestDebt,
                dismissedEpochByType = prefs.dismissedWarningEpochs
            )

            HistoryUiState(
                daysStrip = strip,
                selectedEpochDay = selDay,
                selectedSession = selectedSession,
                selectedSessionIsDemo = selectedIsDemo,
                selectedQualityMetrics = qualityMetrics,
                selectedEpochs = detail.second,
                selectedSoundEvents = detail.third,
                debtSnapshots14Days = snapshots,
                reportRange = rangeOption,
                customStartEpochDay = customBounds.first,
                customEndEpochDay = customBounds.second,
                healthReport = periodInsights.activeReport,
                warnings = periodInsights.warnings,
                exportStatusMessage = exportMsg
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    fun selectDay(epochDay: Long) {
        selectedDayFlow.value = epochDay
    }

    fun selectReportRange(option: ReportRangeOption) {
        reportRangeFlow.value = option
    }

    fun setCustomReportBounds(startEpochDay: Long, endEpochDay: Long) {
        customBoundsFlow.value = startEpochDay to endEpochDay
        reportRangeFlow.value = ReportRangeOption.CUSTOM
    }

    fun dismissWarning(warningTypeName: String) {
        viewModelScope.launch {
            userPreferencesRepository.dismissWarning(warningTypeName, todayEpochFlow.value)
        }
    }

    fun clearExportMessage() {
        exportStatusFlow.value = null
    }

    fun exportCurrentReportCsv(uri: Uri) {
        viewModelScope.launch {
            val report = uiState.value.healthReport ?: return@launch
            val realSessions = sleepRecordRepository
                .getRecentRealSessions(report.startEpochDay, report.endEpochDay)
                .filter { !it.isIncomplete }
            val result = reportExporter.exportCsvToUri(uri, report, realSessions)
            exportStatusFlow.value = result.fold(
                onSuccess = { "Đã xuất CSV (${it} đêm dữ liệu thật)." },
                onFailure = { "Lỗi xuất CSV: ${it.message}" }
            )
        }
    }

    fun exportCurrentReportPdf(uri: Uri) {
        viewModelScope.launch {
            val report = uiState.value.healthReport ?: return@launch
            val realSessions = sleepRecordRepository
                .getRecentRealSessions(report.startEpochDay, report.endEpochDay)
                .filter { !it.isIncomplete }
            val result = reportExporter.exportPdfToUri(uri, report, realSessions)
            exportStatusFlow.value = result.fold(
                onSuccess = { "Đã xuất báo cáo PDF cục bộ thành công." },
                onFailure = { "Lỗi xuất PDF: ${it.message}" }
            )
        }
    }

    fun deleteSession(session: SleepSessionEntity) {
        viewModelScope.launch {
            sleepRecordRepository.deleteSession(session)
        }
    }

    fun logManualSleepForSelectedDay(
        bedHour: Int,
        bedMinute: Int,
        wakeHour: Int,
        wakeMinute: Int,
        wakeMode: WakeMode,
        generateDemoStages: Boolean = false
    ) {
        viewModelScope.launch {
            sleepRecordRepository.logManualSession(
                epochDay = selectedDayFlow.value,
                bedHour = bedHour,
                bedMinute = bedMinute,
                wakeHour = wakeHour,
                wakeMinute = wakeMinute,
                wakeMode = wakeMode,
                generateDemoStages = generateDemoStages
            )
        }
    }
}