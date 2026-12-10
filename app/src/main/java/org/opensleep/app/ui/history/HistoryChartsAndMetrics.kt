package org.opensleep.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opensleep.app.R
import org.opensleep.app.data.local.db.DebtStatusLevel
import org.opensleep.app.data.local.db.SleepStage
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.entity.DailySleepDebtSnapshotEntity
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.domain.model.SleepQualityMetrics
import org.opensleep.app.ui.theme.SleepPalette
import org.opensleep.app.ui.theme.displayLabel
import org.opensleep.app.ui.theme.stageColor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt

data class DaySleepStripItem(
    val epochDay: Long,
    val date: LocalDate,
    val totalSleepMinutes: Int,
    val targetNeedMinutes: Int,
    val isDemoData: Boolean = false
)

@Composable
internal fun DailyHoursStrip(
    days: List<DaySleepStripItem>,
    selectedEpochDay: Long,
    onSelectDay: (Long) -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    val dowFmt = remember(locale) { DateTimeFormatter.ofPattern("EE", locale) }
    val listState = rememberLazyListState()
    LaunchedEffect(days.size, selectedEpochDay) {
        val targetIdx = days.indexOfFirst { it.epochDay == selectedEpochDay }
        if (targetIdx >= 0) {
            listState.animateScrollToItem(index = maxOf(0, targetIdx - 2))
        }
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(days) { item ->
            val isSelected = item.epochDay == selectedEpochDay
            val hours = item.totalSleepMinutes / 60f
            val metTarget = item.totalSleepMinutes >= item.targetNeedMinutes
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isSelected) SleepPalette.PrimaryBlueDim else SleepPalette.SurfaceCard,
                border = if (isSelected) BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)) else null,
                modifier = Modifier
                    .width(70.dp)
                    .clickable { onSelectDay(item.epochDay) }
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.date.format(dowFmt),
                        style = MaterialTheme.typography.labelSmall,
                        color = SleepPalette.OnBackgroundMuted
                    )
                    Text(
                        text = item.date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = SleepPalette.OnBackground
                    )
                    Text(
                        text = when {
                            item.totalSleepMinutes <= 0 -> "--"
                            item.isDemoData -> String.format(locale, "%.1fh*", hours)
                            else -> String.format(locale, "%.1fh", hours)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            item.isDemoData -> SleepPalette.StageRem
                            item.totalSleepMinutes <= 0 -> SleepPalette.OnBackgroundDim
                            metTarget -> SleepPalette.OptimalGreen
                            else -> SleepPalette.StarGold
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun SessionSummaryWithQualityCard(
    session: SleepSessionEntity,
    metrics: SleepQualityMetrics,
    onDelete: () -> Unit
) {
    val locale = LocalLocale.current.platformLocale
    val fmt = remember(locale) { DateTimeFormatter.ofPattern("HH:mm", locale) }
    val offset = ZoneOffset.ofTotalSeconds(session.zoneOffsetSeconds)
    val asleepStr = Instant.ofEpochMilli(session.asleepTimeMs).atOffset(offset).toLocalTime().format(fmt)
    val wakeStr = Instant.ofEpochMilli(session.wakeUpTimeMs).atOffset(offset).toLocalTime().format(fmt)
    var confirmDelete by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (metrics.isDemoData) "Thời gian ngủ [DEMO]" else "Tổng thời gian ngủ (TST)",
                        color = if (metrics.isDemoData) SleepPalette.StageRem else SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        text = metrics.provenance.labelVi,
                        color = SleepPalette.StageRem,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete",
                        tint = SleepPalette.ErrorRed
                    )
                }
            }

            Text(
                text = "${metrics.tstMinutes / 60} giờ ${metrics.tstMinutes % 60} phút",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = SleepPalette.OnBackground
            )

            Text(
                text = "Thiếp đi $asleepStr → Thức dậy $wakeStr · Độ phủ ${metrics.coveragePct}%",
                color = SleepPalette.OnBackgroundMuted,
                style = MaterialTheme.typography.bodySmall
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricBox("Hiệu suất (SE)", metrics.sleepEfficiencyPct?.let { "${it}%" } ?: "--", Modifier.weight(1f))
                MetricBox("Vào giấc (SOL)", metrics.solMinutes?.let { "${it}p" } ?: "--", Modifier.weight(1f))
                MetricBox("Thức đêm (WASO)", metrics.wasoMinutes?.let { "${it}p" } ?: "--", Modifier.weight(1f))
                MetricBox("Trên giường", "${metrics.tibMinutes / 60}h${metrics.tibMinutes % 60}p", Modifier.weight(1f))
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Xóa phiên ngủ này?") },
            text = { Text("Hành động này sẽ xóa phiên ngủ khỏi lịch sử và tự động tính lại nợ ngủ.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) {
                    Text("Xóa phiên", color = SleepPalette.ErrorRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Hủy") }
            }
        )
    }
}

@Composable
internal fun MetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = SleepPalette.BackgroundCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = modifier
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = SleepPalette.OnBackgroundMuted, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = SleepPalette.OnBackground)
        }
    }
}

@Composable
internal fun SleepStages4TierCard(
    epochs: List<SleepEpochEntity>,
    isDemo: Boolean,
    trackingMode: TrackingMode
) {
    val locale = LocalLocale.current.platformLocale
    val timeFmt = remember(locale) { DateTimeFormatter.ofPattern("HH:mm", locale) }
    val zone = remember { java.time.ZoneId.systemDefault() }
    var inspectedIndex by remember { mutableStateOf<Int?>(null) }

    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = if (isDemo) "Biểu đồ mẫu [DEMO]" else "Các khoảng Awake · REM · Core · Deep",
                    color = SleepPalette.OnBackground,
                    fontWeight = FontWeight.Bold
                )
                inspectedIndex?.let { idx ->
                    val ep = epochs.getOrNull(idx)
                    if (ep != null) {
                        val t = Instant.ofEpochMilli(ep.timestampMs).atZone(zone).toLocalTime().format(timeFmt)
                        Text("$t · ${ep.stage.displayLabel()}", color = ep.stage.stageColor(), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (trackingMode == TrackingMode.PASSIVE) {
                Text(
                    text = stringResource(R.string.history_passive_rem_note),
                    color = SleepPalette.WarningAmber,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Row(Modifier.fillMaxWidth().height(160.dp)) {
                Column(
                    Modifier.width(48.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceAround
                ) {
                    Text("Awake", color = SleepPalette.StageAwake, style = MaterialTheme.typography.labelSmall)
                    Text("REM", color = SleepPalette.StageRem, style = MaterialTheme.typography.labelSmall)
                    Text("Core", color = SleepPalette.StageCore, style = MaterialTheme.typography.labelSmall)
                    Text("Deep", color = SleepPalette.StageDeep, style = MaterialTheme.typography.labelSmall)
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(epochs) {
                            detectTapGestures { pos ->
                                inspectedIndex = ((pos.x / size.width) * epochs.size).toInt().coerceIn(0, epochs.lastIndex)
                            }
                        }
                        .pointerInput(epochs) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                inspectedIndex = ((change.position.x / size.width) * epochs.size).toInt().coerceIn(0, epochs.lastIndex)
                            }
                        }
                ) {
                    val rowHeight = size.height / 4f
                    val blockHeight = rowHeight * 0.62f
                    val epochWidth = (size.width / epochs.size).coerceAtLeast(2f)
                    for (row in 0..3) {
                        val yCenter = row * rowHeight + rowHeight / 2f
                        drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, yCenter), Offset(size.width, yCenter), strokeWidth = 1.dp.toPx())
                    }
                    epochs.forEachIndexed { idx, epoch ->
                        val rowIdx = when (epoch.stage) {
                            SleepStage.AWAKE -> 0
                            SleepStage.REM -> 1
                            SleepStage.LIGHT -> 2
                            SleepStage.DEEP -> 3
                        }
                        val topY = rowIdx * rowHeight + (rowHeight - blockHeight) / 2f
                        val leftX = idx * (size.width / epochs.size)
                        drawRoundRect(
                            color = epoch.stage.stageColor(),
                            topLeft = Offset(leftX, topY),
                            size = Size(epochWidth + 0.8f, blockHeight),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }
                    inspectedIndex?.let { idx ->
                        val cursorX = idx * (size.width / epochs.size)
                        drawLine(Color.White.copy(alpha = 0.7f), Offset(cursorX, 0f), Offset(cursorX, size.height), strokeWidth = 1.5.dp.toPx())
                    }
                }
            }
        }
    }
}

@Composable
internal fun StageBreakdownCard(session: SleepSessionEntity) {
    val totalInBedMs = (session.awakeDurationMs + session.sleepDurationMs).coerceAtLeast(1L)
    val rows = listOf(
        SleepStage.AWAKE to session.awakeDurationMs,
        SleepStage.REM to session.remSleepMs,
        SleepStage.LIGHT to session.lightSleepMs,
        SleepStage.DEEP to session.deepSleepMs
    )
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Phân bổ chi tiết", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))) {
                rows.forEach { (stage, ms) ->
                    val f = (ms.toFloat() / totalInBedMs.toFloat()).coerceAtLeast(0f)
                    if (f > 0.01f) Box(Modifier.weight(f).fillMaxHeight().background(stage.stageColor()))
                }
            }
            rows.forEach { (stage, ms) ->
                val mins = (ms / 60_000L).toInt()
                val pct = ((ms * 100f) / totalInBedMs.toFloat()).toInt()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(stage.stageColor()))
                        Text(stage.displayLabel(), color = SleepPalette.OnBackground, fontWeight = FontWeight.Medium)
                    }
                    Text("${mins / 60}h ${mins % 60}p ($pct%)", color = SleepPalette.OnBackgroundMuted, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun SoundEventsCard(events: List<SoundEventEntity>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Âm thanh ban đêm (YAMNet AI)", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
            events.groupBy { it.category }.forEach { (cat, list) ->
                Text("• ${cat.name}: ${list.size} lần ghi nhận", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun DebtTrendAndSimulatorCard(
    snapshots: List<DailySleepDebtSnapshotEntity>,
    missingEpochDays: Set<Long>,
    confidencePct: Int
) {
    val latestDebt = snapshots.lastOrNull()?.cumulativeDebtMinutes ?: 0
    var extraSleepTonightMin by remember { mutableFloatStateOf(30f) }
    val simulatedRecovery = (extraSleepTonightMin * 0.85f).roundToInt().coerceAtMost(90)
    val projectedDebt = max(0, latestDebt - simulatedRecovery)

    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Nợ ngủ 14 ngày (${confidencePct}% tin cậy)", color = SleepPalette.OnBackground, fontWeight = FontWeight.Bold)
                Text("${latestDebt / 60}h ${latestDebt % 60}p", color = SleepPalette.StarGold, fontWeight = FontWeight.Bold)
            }

            Canvas(modifier = Modifier.fillMaxWidth().height(96.dp)) {
                val maxDebt = maxOf(480f, snapshots.maxOfOrNull { it.cumulativeDebtMinutes.toFloat() } ?: 480f)
                val stepX = size.width / maxOf(1, snapshots.size)
                val barW = stepX * 0.6f
                snapshots.forEachIndexed { idx, snap ->
                    val isMissing = snap.dateEpochDay in missingEpochDays
                    val ratio = (snap.cumulativeDebtMinutes / maxDebt).coerceIn(0.05f, 1f)
                    val barH = size.height * ratio
                    val x = idx * stepX + (stepX - barW) / 2f
                    val baseColor = when (snap.debtStatusLevel) {
                        DebtStatusLevel.OPTIMAL -> SleepPalette.OptimalGreen
                        DebtStatusLevel.MILD -> SleepPalette.StarGold
                        DebtStatusLevel.HIGH -> Color(0xFFFB923C)
                        DebtStatusLevel.CRITICAL -> SleepPalette.StageAwake
                    }
                    val color = if (isMissing) baseColor.copy(alpha = 0.25f) else baseColor
                    drawRoundRect(color, Offset(x, size.height - barH), Size(barW, barH), CornerRadius(6f, 6f))
                }
            }

            if (missingEpochDays.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.history_missing_days_note),
                    color = SleepPalette.OnBackgroundDim,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Text(
                text = "Mô phỏng hồi phục: Ngủ thêm +${extraSleepTonightMin.toInt()}p → Nợ còn ${projectedDebt / 60}h ${projectedDebt % 60}p",
                color = SleepPalette.OptimalGreen,
                style = MaterialTheme.typography.labelMedium
            )
            Slider(
                value = extraSleepTonightMin,
                onValueChange = { extraSleepTonightMin = it },
                valueRange = 0f..90f,
                steps = 5
            )
        }
    }
}
