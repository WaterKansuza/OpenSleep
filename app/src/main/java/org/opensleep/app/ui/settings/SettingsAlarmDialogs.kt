package org.opensleep.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AlarmEditDialog(
    initial: AlarmConfigEntity,
    onSave: (AlarmConfigEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val timeState = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    var label by remember { mutableStateOf(initial.label) }
    var bitmask by remember { mutableIntStateOf(initial.daysOfWeekBitmask) }
    var smartWindow by remember { mutableIntStateOf(initial.smartWindowMinutes) }
    var debtAware by remember { mutableStateOf(initial.debtAwareOverride) }
    var vibrate by remember { mutableStateOf(initial.vibrateEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "Thêm báo thức" else "Chỉnh sửa báo thức") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TimeInput(state = timeState)
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Nhãn báo thức") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Lặp lại theo thứ:", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").forEachIndexed { idx, dayLabel ->
                        val selected = (bitmask and (1 shl idx)) != 0
                        FilterChip(
                            selected = selected,
                            onClick = { bitmask = bitmask xor (1 shl idx) },
                            label = { Text(dayLabel) }
                        )
                    }
                }
                Text("Cửa sổ Smart Wake:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Tắt", 15 to "15p", 30 to "30p").forEach { (win, text) ->
                        FilterChip(
                            selected = smartWindow == win,
                            onClick = { smartWindow = win },
                            label = { Text(text) }
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Tự thu hẹp khi nợ ngủ cao", modifier = Modifier.weight(1f))
                    Switch(checked = debtAware, onCheckedChange = { debtAware = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Rung khi báo thức", modifier = Modifier.weight(1f))
                    Switch(checked = vibrate, onCheckedChange = { vibrate = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    initial.copy(
                        label = label.ifBlank { "Báo thức" },
                        hour = timeState.hour,
                        minute = timeState.minute,
                        daysOfWeekBitmask = bitmask,
                        isEnabled = true,
                        smartWindowMinutes = smartWindow,
                        debtAwareOverride = debtAware,
                        vibrateEnabled = vibrate
                    )
                )
            }) { Text("Lưu") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
internal fun ChronotypeQuizDialog(
    onSubmit: (List<Int>) -> Unit,
    onDismiss: () -> Unit
) {
    val questions = listOf(
        "Nếu tự do chọn giờ dậy ngày nghỉ, bạn muốn dậy lúc?" to listOf("Trước 07:00", "07:00–08:30", "08:30–10:30", "Sau 10:30"),
        "Nếu không đặt báo thức, bạn thường buồn ngủ nhất lúc?" to listOf("Trước 22:00", "22:00–23:30", "23:30–01:30", "Sau 01:30"),
        "Khung giờ bạn làm việc trí óc hiệu quả nhất?" to listOf("Sáng sớm", "Giữa sáng/chiều", "Chiều tối", "Đêm khuya"),
        "30 phút đầu sau khi thức dậy, bạn cảm thấy thế nào?" to listOf("Tỉnh táo ngay", "Khá ổn", "Hơi uể oải", "Rất khó tỉnh"),
        "Nếu phải làm việc lúc 23:00, bạn thấy thế nào?" to listOf("Rất mệt", "Hơi mệt", "Bình thường", "Rất tỉnh táo")
    )
    val selections = remember { mutableStateListOf(1, 1, 1, 1, 1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Khảo sát Chronotype nhanh") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                questions.forEachIndexed { qIdx, (prompt, options) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${qIdx + 1}. $prompt", style = MaterialTheme.typography.labelMedium)
                        options.forEachIndexed { optIdx, optText ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                RadioButton(
                                    selected = selections[qIdx] == optIdx,
                                    onClick = { selections[qIdx] = optIdx }
                                )
                                Text(optText, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(selections.toList()) }) { Text("Áp dụng") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}
