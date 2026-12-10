package org.opensleep.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.ui.theme.SleepPalette

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualSleepEntryDialog(
    onSave: (bedHour: Int, bedMinute: Int, wakeHour: Int, wakeMinute: Int, WakeMode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var bedHour by remember { mutableIntStateOf(23) }
    var bedMinute by remember { mutableIntStateOf(0) }
    var wakeHour by remember { mutableIntStateOf(6) }
    var wakeMinute by remember { mutableIntStateOf(30) }
    var pickBedTime by remember { mutableStateOf(false) }
    var pickWakeTime by remember { mutableStateOf(false) }
    var isNatural by remember { mutableStateOf(true) }
    var withDemoStages by remember { mutableStateOf(false) }

    fun adjustBed(deltaMin: Int) {
        val next = (((bedHour * 60 + bedMinute + deltaMin) % 1440) + 1440) % 1440
        bedHour = next / 60
        bedMinute = next % 60
    }

    fun adjustWake(deltaMin: Int) {
        val next = (((wakeHour * 60 + wakeMinute + deltaMin) % 1440) + 1440) % 1440
        wakeHour = next / 60
        wakeMinute = next % 60
    }

    val bedTotal = bedHour * 60 + bedMinute
    val wakeTotal = wakeHour * 60 + wakeMinute
    val sleepMin = (((wakeTotal - bedTotal) % 1440) + 1440) % 1440

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ghi nhận giấc ngủ (từng phút)") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = { pickBedTime = true },
                    color = SleepPalette.BackgroundCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Giờ bắt đầu ngủ", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = String.format(LocalLocale.current.platformLocale, "%02d:%02d", bedHour, bedMinute),
                                color = SleepPalette.StageRem,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(-15 to "-15p", -1 to "-1p", 1 to "+1p", 15 to "+15p").forEach { (delta, lbl) ->
                                OutlinedButton(
                                    onClick = { adjustBed(delta) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(lbl, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                Surface(
                    onClick = { pickWakeTime = true },
                    color = SleepPalette.BackgroundCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Giờ thức dậy", color = SleepPalette.OnBackgroundMuted, style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = String.format(LocalLocale.current.platformLocale, "%02d:%02d", wakeHour, wakeMinute),
                                color = SleepPalette.StarGold,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(-15 to "-15p", -1 to "-1p", 1 to "+1p", 15 to "+15p").forEach { (delta, lbl) ->
                                OutlinedButton(
                                    onClick = { adjustWake(delta) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(lbl, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                Text(
                    text = if (sleepMin > 0) {
                        "Thời lượng: ${sleepMin / 60} giờ ${sleepMin % 60} phút"
                    } else {
                        "Giờ thức dậy phải khác giờ đi ngủ"
                    },
                    color = if (sleepMin > 0) SleepPalette.OptimalGreen else SleepPalette.ErrorRed,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Không báo thức (Tự nhiên)", modifier = Modifier.weight(1f))
                    Switch(checked = isNatural, onCheckedChange = { isNatural = it })
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tạo chu kỳ mẫu [DEMO]")
                        Text("Sẽ tách khỏi báo cáo thật", style = MaterialTheme.typography.labelSmall, color = SleepPalette.StageRem)
                    }
                    Switch(checked = withDemoStages, onCheckedChange = { withDemoStages = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = sleepMin > 0,
                onClick = {
                    val mode = if (isNatural) WakeMode.NATURAL_NO_ALARM else WakeMode.HARD_ALARM
                    onSave(bedHour, bedMinute, wakeHour, wakeMinute, mode, withDemoStages)
                }
            ) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )

    if (pickBedTime) {
        val state = rememberTimePickerState(initialHour = bedHour, initialMinute = bedMinute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickBedTime = false },
            confirmButton = {
                TextButton(onClick = {
                    bedHour = state.hour
                    bedMinute = state.minute
                    pickBedTime = false
                }) { Text("Xác nhận") }
            },
            dismissButton = { TextButton(onClick = { pickBedTime = false }) { Text("Hủy") } },
            text = { TimePicker(state = state) }
        )
    }

    if (pickWakeTime) {
        val state = rememberTimePickerState(initialHour = wakeHour, initialMinute = wakeMinute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickWakeTime = false },
            confirmButton = {
                TextButton(onClick = {
                    wakeHour = state.hour
                    wakeMinute = state.minute
                    pickWakeTime = false
                }) { Text("Xác nhận") }
            },
            dismissButton = { TextButton(onClick = { pickWakeTime = false }) { Text("Hủy") } },
            text = { TimePicker(state = state) }
        )
    }
}
