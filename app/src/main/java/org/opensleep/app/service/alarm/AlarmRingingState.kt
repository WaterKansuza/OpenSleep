package org.opensleep.app.service.alarm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class AlarmRingingUiState(
    val isRinging: Boolean = false,
    val alarmId: Long = -1L,
    val label: String = "Đã đến giờ thức dậy",
    val canSnooze: Boolean = true
)

@Singleton
class AlarmRingingState @Inject constructor() {
    private val _state = MutableStateFlow(AlarmRingingUiState())
    val state: StateFlow<AlarmRingingUiState> = _state.asStateFlow()

    fun markRinging(alarmId: Long, label: String) {
        _state.value = AlarmRingingUiState(
            isRinging = true,
            alarmId = alarmId,
            label = label,
            canSnooze = alarmId != -1L
        )
    }

    fun markStopped() {
        _state.value = AlarmRingingUiState(isRinging = false)
    }
}
