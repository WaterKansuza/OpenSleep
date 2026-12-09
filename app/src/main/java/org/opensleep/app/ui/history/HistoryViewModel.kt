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
import org.opensleep.app.data.local.db.entity.DreamJournalEntity
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SessionNoteCrossRef
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.data.local.db.entity.UserSleepProfileEntity
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepInsightsEngine
import org.opensleep.app.domain.model.SleepHealthReport
import org.opensleep.app.domain.model.SleepHealthWarning
import org.opensleep.app.domain.model.SleepNoteImpact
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
    val missingDebtEpochDays: Set<Long> = emptySet(),
    val debtConfidencePct: Int = 0,
    val reportRange: ReportRangeOption = ReportRangeOption.LAST_7_DAYS,
    val customStartEpochDay: Long = LocalDate.now().minusDays(13).toEpochDay(),
    val customEndEpochDay: Long = LocalDate.now().toEpochDay(),
    val healthReport: SleepHealthReport? = null,
    val warnings: List<SleepHealthWarning> = emptyList(),
    val dreamSearchQuery: String = "",
    val dreams: List<DreamJournalEntity> = emptyList(),
    val noteImpacts: List<SleepNoteImpact> = emptyList(),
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
    private val dreamSearchQueryFlow = MutableStateFlow("")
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
    private val journalAndHabitsFlow = combine(
        sleepRecordRepository.observeAllDreams(),
        dreamSearchQueryFlow,
        sleepRecordRepository.observeAllNotes(),
        sleepRecordRepository.observeAllSessionNoteCrossRefs()
    ) { dreams, query, notes, crossRefs ->
        val filteredDreams = if (query.isBlank()) {
            dreams
        } else {
            val q = query.trim().lowercase()
            dreams.filter { it.content.lowercase().contains(q) }
        }
        JournalAndNotesBundle(query, filteredDreams, notes, crossRefs)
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
            exportStatusFlow,
            sleepRecordRepository.observeMoodsInRange(todayEpoch - 89, todayEpoch),
            sleepRecordRepository.observeSoundEventsInRange(todayEpoch - 6, todayEpoch),
            journalAndHabitsFlow
        ) { array ->
            @Suppress("UNCHECKED_CAST")
            val sessions90 = array[0] as List<SleepSessionEntity>
            val profile = array[1] as UserSleepProfileEntity
            @Suppress("UNCHECKED_CAST")
            val snapshots = array[2] as List<DailySleepDebtSnapshotEntity>
            val prefs = array[3] as UserPreferencesState
            val selDay = array[4] as Long
            @Suppress("UNCHECKED_CAST")
            val detail = array[5] as Triple<SleepSessionEntity?, List<SleepEpochEntity>, List<SoundEventEntity>>
            val rangeOption = array[6] as ReportRangeOption
            @Suppress("UNCHECKED_CAST")
            val customBounds = array[7] as Pair<Long, Long>
            val exportMsg = array[8] as String?
            @Suppress("UNCHECKED_CAST")
            val moods90 = array[9] as List<MoodEntryEntity>
            @Suppress("UNCHECKED_CAST")
            val sounds7d = array[10] as List<SoundEventEntity>
            val journalBundle = array[11] as JournalAndNotesBundle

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

            val missingDebtDays = ((todayEpoch - 13)..todayEpoch).filter { day ->
                sessionsByDay[day].orEmpty().none { !it.isDemo && !it.isIncomplete && it.sleepDurationMs > 0L }
            }.toSet()
            val debtConfPct = (((14 - missingDebtDays.size) / 14f) * 100f).toInt().coerceIn(0, 100)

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
            val moods7d = moods90.filter { it.dateEpochDay in (todayEpoch - 6)..todayEpoch }
            val soundMap7d = sounds7d.groupBy { it.sessionId }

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
                dismissedEpochByType = prefs.dismissedWarningEpochs,
                restDaysBitmask = prefs.restDaysBitmask
            )

            val noteImpacts = insightsEngine.computeNoteImpacts(
                sessions = sessions90,
                notes = journalBundle.notes,
                crossRefs = journalBundle.crossRefs,
                moods = moods90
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
                missingDebtEpochDays = missingDebtDays,
                debtConfidencePct = debtConfPct,
                reportRange = rangeOption,
                customStartEpochDay = customBounds.first,
                customEndEpochDay = customBounds.second,
                healthReport = periodInsights.activeReport,
                warnings = periodInsights.warnings,
                dreamSearchQuery = journalBundle.query,
                dreams = journalBundle.dreams,
                noteImpacts = noteImpacts,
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

    fun updateDreamSearchQuery(query: String) {
        dreamSearchQueryFlow.value = query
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
                onSuccess = { "CSV ($it)" },
                onFailure = { "CSV error: ${it.message}" }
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
                onSuccess = { "PDF OK" },
                onFailure = { "PDF error: ${it.message}" }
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

private data class JournalAndNotesBundle(
    val query: String,
    val dreams: List<DreamJournalEntity>,
    val notes: List<SleepNoteEntity>,
    val crossRefs: List<SessionNoteCrossRef>
)
