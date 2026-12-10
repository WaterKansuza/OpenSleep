package org.opensleep.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opensleep.app.R
import org.opensleep.app.data.local.db.entity.DreamJournalEntity
import org.opensleep.app.domain.model.SleepHealthReport
import org.opensleep.app.domain.model.SleepHealthWarning
import org.opensleep.app.domain.model.SleepNoteImpact
import org.opensleep.app.domain.model.WarningSeverity
import org.opensleep.app.ui.theme.SleepPalette
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReportAndRegularityTab(
    uiState: HistoryUiState,
    onSelectReportRange: (ReportRangeOption) -> Unit,
    onSetCustomReportBounds: (Long, Long) -> Unit,
    onDismissWarning: (String) -> Unit,
    onLaunchCsvExport: () -> Unit,
    onLaunchPdfExport: () -> Unit
) {
    val report = uiState.healthReport ?: return
    var showCustomStartPicker by remember { mutableStateOf(false) }
    var showCustomEndPicker by remember { mutableStateOf(false) }
    var pendingCustomStartDay by remember { mutableLongStateOf(uiState.customStartEpochDay) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = uiState.reportRange == ReportRangeOption.LAST_7_DAYS,
            onClick = { onSelectReportRange(ReportRangeOption.LAST_7_DAYS) },
            label = { Text(stringResource(R.string.history_range_7d)) }
        )
        FilterChip(
            selected = uiState.reportRange == ReportRangeOption.LAST_30_DAYS,
            onClick = { onSelectReportRange(ReportRangeOption.LAST_30_DAYS) },
            label = { Text(stringResource(R.string.history_range_30d)) }
        )
        FilterChip(
            selected = uiState.reportRange == ReportRangeOption.CUSTOM,
            onClick = { showCustomStartPicker = true },
            label = { Text(stringResource(R.string.history_range_custom)) }
        )
    }

    Text(
        text = stringResource(R.string.non_diagnostic_disclaimer),
        color = SleepPalette.OnBackgroundDim,
        style = MaterialTheme.typography.labelSmall
    )

    uiState.warnings.forEach { warning ->
        WarningCard(warning = warning, onDismiss = { onDismissWarning(warning.type.name) })
    }

    ReportOverviewCard(report = report)
    RegularitySummaryCard(report = report)

    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Xuất báo cáo ngoại tuyến", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onLaunchCsvExport, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Xuất CSV")
                }
                OutlinedButton(onClick = onLaunchPdfExport, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Xuất PDF")
                }
            }
        }
    }

    if (showCustomStartPicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = uiState.customStartEpochDay * 86_400_000L
        )
        DatePickerDialog(
            onDismissRequest = { showCustomStartPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = dateState.selectedDateMillis
                    if (millis != null) {
                        pendingCustomStartDay = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    }
                    showCustomStartPicker = false
                    showCustomEndPicker = true
                }) { Text("Ngày kết thúc") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomStartPicker = false }) { Text("Hủy") }
            }
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showCustomEndPicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = uiState.customEndEpochDay * 86_400_000L
        )
        DatePickerDialog(
            onDismissRequest = { showCustomEndPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = dateState.selectedDateMillis
                    val endDay = if (millis != null) {
                        Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate().toEpochDay()
                    } else {
                        uiState.customEndEpochDay
                    }
                    showCustomEndPicker = false
                    onSetCustomReportBounds(pendingCustomStartDay, endDay)
                }) { Text("Áp dụng") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomEndPicker = false }) { Text("Hủy") }
            }
        ) {
            DatePicker(state = dateState)
        }
    }
}

@Composable
internal fun DreamJournalTab(
    query: String,
    dreams: List<DreamJournalEntity>,
    onQueryChange: (String) -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    val dateFmt = remember(locale) { DateTimeFormatter.ofPattern("dd/MM/yyyy", locale) }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        placeholder = { Text(stringResource(R.string.history_dream_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    if (dreams.isEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.history_dream_empty),
                color = SleepPalette.OnBackgroundMuted,
                modifier = Modifier.padding(20.dp)
            )
        }
    } else {
        dreams.forEach { dream ->
            Card(
                colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = LocalDate.ofEpochDay(dream.dateEpochDay).format(dateFmt),
                        color = SleepPalette.StageRem,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = dream.content,
                        color = SleepPalette.OnBackground,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
internal fun HabitsImpactTab(impacts: List<SleepNoteImpact>) {
    if (impacts.isEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.history_habits_empty),
                color = SleepPalette.OnBackgroundMuted,
                modifier = Modifier.padding(20.dp)
            )
        }
    } else {
        impacts.forEach { impact ->
            val deltaColor = if (impact.deltaSleepMinutesVsBaseline >= 0) {
                SleepPalette.OptimalGreen
            } else {
                SleepPalette.WarningAmber
            }
            val sign = if (impact.deltaSleepMinutesVsBaseline >= 0) "+" else ""
            Card(
                colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(impact.noteName, color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                        Text("${impact.sessionCount} phiên", color = SleepPalette.StageRem, style = MaterialTheme.typography.labelMedium)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "Ngủ TB: ${impact.avgSleepMinutes / 60}h ${impact.avgSleepMinutes % 60}p ($sign${impact.deltaSleepMinutesVsBaseline}p)",
                            color = deltaColor,
                            style = MaterialTheme.typography.bodySmall
                        )
                        impact.avgEfficiencyPct?.let { se ->
                            Text("SE ${se}%", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    impact.avgEnergyScore?.let { e ->
                        Text(
                            text = "Năng lượng sáng TB: ${String.format(LocalLocale.current.platformLocale, "%.1f", e)}/5",
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WarningCard(warning: SleepHealthWarning, onDismiss: () -> Unit) {
    val accent = if (warning.severity == WarningSeverity.ATTENTION) Color(0xFFFB923C) else SleepPalette.StarGold
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    Text(warning.title, color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDismiss) {
                    Text("Ẩn 3 ngày", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(warning.message, color = SleepPalette.OnBackground, style = MaterialTheme.typography.bodySmall)
            Text(
                text = "${warning.evidenceSummary} · Độ tin cậy ${warning.confidencePct}%",
                color = SleepPalette.OnBackgroundMuted,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun ReportOverviewCard(report: SleepHealthReport) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Báo cáo: ${report.rangeLabel}", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
            Text(
                text = "Độ phủ dữ liệu thật: ${report.validNightsCount}/${report.totalDays} đêm (${report.coveragePct}%)",
                color = SleepPalette.OnBackgroundMuted,
                style = MaterialTheme.typography.bodySmall
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox("TB / đêm", "${report.avgSleepMinutes / 60}h ${report.avgSleepMinutes % 60}p", Modifier.weight(1f))
                MetricBox("Trung vị", "${report.medianSleepMinutes / 60}h ${report.medianSleepMinutes % 60}p", Modifier.weight(1f))
                MetricBox("Hiệu suất TB", report.avgEfficiencyPct?.let { "${it}%" } ?: "--", Modifier.weight(1f))
            }
            report.observations.forEach { obs ->
                Text("• $obs", color = SleepPalette.OnBackground, style = MaterialTheme.typography.bodySmall)
            }
            if (report.excludedDemoCount > 0) {
                Text(
                    text = "• Đã tự động tách ${report.excludedDemoCount} bản ghi [DEMO] khỏi báo cáo.",
                    color = SleepPalette.StageRem,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun RegularitySummaryCard(report: SleepHealthReport) {
    val reg = report.regularity
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Độ đều đặn nhịp ngủ", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
            if (!reg.hasSufficientData) {
                Text(
                    text = "Cần tối thiểu ${reg.requiredNights} đêm dữ liệu thật để kết luận xu hướng.",
                    color = SleepPalette.StarGold,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricBox("Giờ ngủ", "${reg.typicalBedtimeLabel} (±${reg.bedtimeVariabilityMin}p)", Modifier.weight(1f))
                MetricBox("Giờ dậy", "${reg.typicalWakeLabel} (±${reg.wakeVariabilityMin}p)", Modifier.weight(1f))
                MetricBox("Điểm giữa", reg.sleepMidpointLabel, Modifier.weight(1f))
            }
            reg.socialJetlagMinutes?.let { shift ->
                Text(
                    text = stringResource(R.string.history_social_jetlag, shift),
                    color = if (shift >= 90) SleepPalette.WarningAmber else SleepPalette.OnBackgroundMuted,
                    fontWeight = if (shift >= 90) FontWeight.SemiBold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}
