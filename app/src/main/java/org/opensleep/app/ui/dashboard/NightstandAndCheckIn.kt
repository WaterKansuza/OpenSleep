package org.opensleep.app.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.ui.theme.SleepPalette
import org.opensleep.app.ui.theme.displayLabel
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@Composable
internal fun SleepModeOptionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else SleepPalette.BackgroundCard,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f)
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else SleepPalette.OnBackgroundMuted,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) SleepPalette.OnBackground else SleepPalette.OnBackgroundMuted,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) accent else SleepPalette.OnBackgroundDim,
                maxLines = 1
            )
        }
    }
}

@Composable
fun NightstandTrackingOverlay(
    uiState: TodayUiState,
    liveWaveFlow: Flow<Float>,
    onStopTracking: () -> Unit
) {
    var currentTime by remember { mutableStateOf(LocalTime.now()) }
    val waveSamples = remember { mutableStateListOf<Float>() }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = LocalTime.now()
            delay(1000L)
        }
    }

    LaunchedEffect(uiState.tracking.isTracking) {
        liveWaveFlow.collect { s ->
            waveSamples.add(s)
            if (waveSamples.size > 60) waveSamples.removeAt(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SleepPalette.OledPureBlack)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "${uiState.tracking.trackingMode.name} · ${uiState.tracking.wakeMode.name}",
            color = SleepPalette.OnBackgroundDim,
            style = MaterialTheme.typography.labelSmall
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = currentTime.format(DateTimeFormatter.ofPattern("HH:mm", LocalLocale.current.platformLocale)),
                fontSize = 68.sp,
                fontWeight = FontWeight.Thin,
                color = SleepPalette.OnBackgroundMuted
            )
            Text(
                text = "Giai đoạn: ${uiState.tracking.currentStage.displayLabel()}",
                color = SleepPalette.OnBackgroundMuted,
                style = MaterialTheme.typography.bodyMedium
            )
            uiState.tracking.latestBreathingBpm?.let { bpm ->
                Text(
                    text = "Nhịp thở: ${String.format(LocalLocale.current.platformLocale, "%.1f", bpm)} lần/phút",
                    color = SleepPalette.StageRem,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            if (waveSamples.size > 4) {
                Canvas(modifier = Modifier.fillMaxWidth(0.7f).height(44.dp)) {
                    val path = Path()
                    val maxAbs = maxOf(0.05f, waveSamples.maxOf { abs(it) })
                    val step = size.width / (waveSamples.size - 1)
                    waveSamples.forEachIndexed { idx, v ->
                        val y = size.height / 2f - (v / maxAbs) * (size.height * 0.42f)
                        if (idx == 0) path.moveTo(0f, y) else path.lineTo(idx * step, y)
                    }
                    drawPath(
                        path = path,
                        color = SleepPalette.StageRem.copy(alpha = 0.5f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        OutlinedButton(
            onClick = onStopTracking,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, SleepPalette.OnBackgroundDim),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SleepPalette.OnBackgroundMuted)
        ) {
            Text("Thức dậy & Kết thúc theo dõi", fontWeight = FontWeight.SemiBold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MorningCheckInDialog(
    notes: List<SleepNoteEntity>,
    onSubmit: (Int, Set<Long>, String) -> Unit,
    onDismiss: () -> Unit
) {
    var energyScore by remember { mutableStateOf(4) }
    val selectedNotes = remember { mutableStateListOf<Long>() }
    var dreamText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chào buổi sáng! Bạn thấy thế nào?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Mức độ tỉnh táo: $energyScore/5")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    (1..5).forEach { score ->
                        FilterChip(
                            selected = energyScore == score,
                            onClick = { energyScore = score },
                            label = { Text("$score") }
                        )
                    }
                }
                Text("Thói quen tối qua:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    notes.forEach { note ->
                        val checked = note.id in selectedNotes
                        FilterChip(
                            selected = checked,
                            onClick = {
                                if (checked) selectedNotes.remove(note.id) else selectedNotes.add(note.id)
                            },
                            label = { Text(note.name, maxLines = 1) }
                        )
                    }
                }
                OutlinedTextField(
                    value = dreamText,
                    onValueChange = { dreamText = it },
                    label = { Text("Ghi nhanh giấc mơ (tùy chọn)") },
                    singleLine = false,
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(energyScore, selectedNotes.toSet(), dreamText) }) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Bỏ qua") }
        }
    )
}
