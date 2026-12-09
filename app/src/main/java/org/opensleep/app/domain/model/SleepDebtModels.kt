package org.opensleep.app.domain.model

import org.opensleep.app.data.local.db.DebtStatusLevel

data class CircadianForecast(
    val morningPeakStartMin: Int,      // Phút trong ngày [0..1439]
    val morningPeakEndMin: Int,
    val afternoonDipStartMin: Int,     // Khung giờ vàng cho Power Nap
    val afternoonDipEndMin: Int,
    val eveningPeakStartMin: Int,      // "Second wind" buổi tối
    val eveningPeakEndMin: Int,
    val melatoninWindowStartMin: Int,  // Giờ đi ngủ tối ưu
    val melatoninWindowEndMin: Int
)

data class DailySleepAggregate(
    val dateEpochDay: Long,
    val hasData: Boolean,
    val nightSleepMinutes: Int,
    val napSleepMinutes: Int,
    val weightedQualityFactor: Float
)

data class SleepDebtAnalysis(
    val dateEpochDay: Long,
    val activeSleepNeedMinutes: Int,
    val nightSleepMinutes: Int,
    val napSleepMinutes: Int,
    val effectiveSleepMinutes: Int,
    val dailyDeltaMinutes: Int,
    val cumulativeDebtMinutes: Int,
    val statusLevel: DebtStatusLevel,
    val circadianForecast: CircadianForecast,
    val recommendedNapMinutes: Int,     // 0 if not needed, 20-25 if debt high
    val typicalWakeMinutesOfDay: Int = 420,
    val trackedDaysInWindow: Int = 0,
    val missingDaysInWindow: Int = 14,
    val confidencePct: Int = 0,
    val isLowConfidence: Boolean = true,
    val hasDataForTargetDay: Boolean = false,
    val isHighDebtSafetyCaution: Boolean = false
)

data class RepaymentDayStep(
    val dayIndex: Int,
    val extraSleepMinutes: Int,
    val expectedDebtAfterMin: Int
)

enum class EnergyLevel {
    HIGH,
    MODERATE,
    LOW,
    DEPLETED
}

enum class CircadianPhase {
    MORNING_PEAK,
    AFTERNOON_DIP,
    EVENING_PEAK,
    MELATONIN_WINDOW,
    SLEEP_BASELINE
}

data class TodayEnergyScore(
    val score: Int,
    val level: EnergyLevel,
    val circadianPhase: CircadianPhase,
    val confidencePct: Int,
    val isNonDiagnostic: Boolean = true
)
