package org.opensleep.app.ui.history

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opensleep.app.R
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.ui.theme.SleepPalette
import java.time.LocalDate

@Composable
fun HistoryDetailRoute(
    uiState: HistoryUiState,
    onSelectDay: (Long) -> Unit,
    onLogManualSleep: (Int, Int, Int, Int, WakeMode, Boolean) -> Unit,
    onDeleteSession: (SleepSessionEntity) -> Unit,
    onSelectReportRange: (ReportRangeOption) -> Unit,
    onSetCustomReportBounds: (Long, Long) -> Unit = { _, _ -> },
    onUpdateDreamSearch: (String) -> Unit = {},
    onDismissWarning: (String) -> Unit,
    onExportCsv: (Uri) -> Unit,
    onExportPdf: (Uri) -> Unit,
    onClearExportMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    var subTab by remember { mutableIntStateOf(0) } // 0 = Nights, 1 = Reports, 2 = Dreams, 3 = Habits
    var showManualDialog by remember { mutableStateOf(false) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let(onExportCsv) }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri -> uri?.let(onExportPdf) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SleepPalette.BackgroundDark)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.history_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = SleepPalette.OnBackground
            )
            if (subTab == 0) {
                FilledTonalButton(onClick = { showManualDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ghi bù")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text(stringResource(R.string.history_tab_nights)) }
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text(stringResource(R.string.history_tab_reports)) }
            )
            FilterChip(
                selected = subTab == 2,
                onClick = { subTab = 2 },
                label = { Text(stringResource(R.string.history_tab_dreams)) }
            )
            FilterChip(
                selected = subTab == 3,
                onClick = { subTab = 3 },
                label = { Text(stringResource(R.string.history_tab_habits)) }
            )
        }

        uiState.exportStatusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceElevated)) {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, color = SleepPalette.OptimalGreen, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onClearExportMessage) { Text("Đóng") }
                }
            }
        }

        when (subTab) {
            0 -> {
                DailyHoursStrip(
                    days = uiState.daysStrip,
                    selectedEpochDay = uiState.selectedEpochDay,
                    onSelectDay = onSelectDay
                )

                val session = uiState.selectedSession
                val metrics = uiState.selectedQualityMetrics
                if (session == null || metrics == null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Chưa có bản ghi giấc ngủ cho ngày này.", color = SleepPalette.OnBackgroundMuted)
                            TextButton(onClick = { showManualDialog = true }) {
                                Text("+ Nhập thủ công giấc ngủ")
                            }
                        }
                    }
                } else {
                    SessionSummaryWithQualityCard(
                        session = session,
                        metrics = metrics,
                        onDelete = { onDeleteSession(session) }
                    )
                    if (uiState.selectedEpochs.isNotEmpty()) {
                        SleepStages4TierCard(
                            epochs = uiState.selectedEpochs,
                            isDemo = uiState.selectedSessionIsDemo,
                            trackingMode = session.trackingMode
                        )
                    }
                    StageBreakdownCard(session = session)
                    if (uiState.selectedSoundEvents.isNotEmpty()) {
                        SoundEventsCard(events = uiState.selectedSoundEvents)
                    }
                }

                if (uiState.debtSnapshots14Days.isNotEmpty()) {
                    DebtTrendAndSimulatorCard(
                        snapshots = uiState.debtSnapshots14Days,
                        missingEpochDays = uiState.missingDebtEpochDays,
                        confidencePct = uiState.debtConfidencePct
                    )
                }
            }
            1 -> ReportAndRegularityTab(
                uiState = uiState,
                onSelectReportRange = onSelectReportRange,
                onSetCustomReportBounds = onSetCustomReportBounds,
                onDismissWarning = onDismissWarning,
                onLaunchCsvExport = {
                    csvLauncher.launch("opensleep_report_${LocalDate.now()}.csv")
                },
                onLaunchPdfExport = {
                    pdfLauncher.launch("opensleep_report_${LocalDate.now()}.pdf")
                }
            )
            2 -> DreamJournalTab(
                query = uiState.dreamSearchQuery,
                dreams = uiState.dreams,
                onQueryChange = onUpdateDreamSearch
            )
            3 -> HabitsImpactTab(impacts = uiState.noteImpacts)
        }
    }

    if (showManualDialog) {
        ManualSleepEntryDialog(
            onSave = { bedH, bedM, wakeH, wakeM, mode, demo ->
                onLogManualSleep(bedH, bedM, wakeH, wakeM, mode, demo)
                showManualDialog = false
            },
            onDismiss = { showManualDialog = false }
        )
    }
}
