package org.opensleep.app.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opensleep.app.R
import org.opensleep.app.data.local.db.DebtStatusLevel
import org.opensleep.app.domain.model.BedtimeRecommendation
import org.opensleep.app.domain.model.ChronotypeAssessment
import org.opensleep.app.domain.model.CircadianForecast
import org.opensleep.app.domain.model.EnergyLevel
import org.opensleep.app.domain.model.SleepDebtAnalysis
import org.opensleep.app.domain.model.TodayEnergyScore
import org.opensleep.app.ui.theme.SleepPalette
import java.time.LocalTime
import java.util.Locale

@Composable
internal fun TodayEnergyAndDebtCard(
    analysis: SleepDebtAnalysis?,
    energyScore: TodayEnergyScore?,
    chronotype: ChronotypeAssessment?
) {
    if (analysis == null) return
    val debtColor = when (analysis.statusLevel) {
        DebtStatusLevel.OPTIMAL -> SleepPalette.DebtOptimal
        DebtStatusLevel.MILD -> SleepPalette.DebtMild
        DebtStatusLevel.HIGH -> SleepPalette.DebtHigh
        DebtStatusLevel.CRITICAL -> SleepPalette.DebtCritical
    }
    val energyColor = when (energyScore?.level) {
        EnergyLevel.HIGH -> SleepPalette.OptimalGreen
        EnergyLevel.MODERATE -> SleepPalette.StarGold
        EnergyLevel.LOW -> SleepPalette.DebtHigh
        EnergyLevel.DEPLETED -> SleepPalette.ErrorRed
        null -> SleepPalette.OnBackgroundMuted
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (analysis.isHighDebtSafetyCaution) {
            Surface(
                color = SleepPalette.ErrorRed.copy(alpha = 0.14f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, SleepPalette.ErrorRed.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = SleepPalette.ErrorRed)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.today_safety_caution_title),
                            color = SleepPalette.OnBackground,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.today_safety_caution_body),
                            color = SleepPalette.OnBackgroundMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = energyColor)
                        Text(
                            text = stringResource(R.string.today_energy_title),
                            color = SleepPalette.OnBackground,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    energyScore?.let { e ->
                        Text(
                            text = stringResource(R.string.today_energy_score, e.score),
                            color = energyColor,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            R.string.today_debt_label,
                            analysis.cumulativeDebtMinutes / 60,
                            analysis.cumulativeDebtMinutes % 60
                        ),
                        color = debtColor,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    chronotype?.let { ct ->
                        Surface(
                            color = SleepPalette.SurfaceElevated,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = ct.chronotype.name.replace('_', ' '),
                                color = SleepPalette.StageRem,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(
                        R.string.today_confidence_label,
                        analysis.confidencePct,
                        analysis.trackedDaysInWindow
                    ),
                    color = if (analysis.isLowConfidence) SleepPalette.WarningAmber else SleepPalette.OnBackgroundMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                if (analysis.missingDaysInWindow > 0) {
                    Text(
                        text = stringResource(R.string.today_low_confidence_hint, analysis.missingDaysInWindow),
                        color = SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Text(
                    text = stringResource(R.string.non_diagnostic_disclaimer),
                    color = SleepPalette.OnBackgroundDim,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
internal fun CircadianForecastCard(forecast: CircadianForecast) {
    val now = LocalTime.now()
    val nowMin = now.hour * 60 + now.minute

    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = stringResource(R.string.today_circadian_title),
                color = SleepPalette.OnBackground,
                fontWeight = FontWeight.Bold
            )

            Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                drawRoundRect(
                    color = SleepPalette.SurfaceElevated,
                    topLeft = Offset(0f, 4.dp.toPx()),
                    size = Size(size.width, 14.dp.toPx()),
                    cornerRadius = CornerRadius(8f, 8f)
                )

                fun drawCircadianBand(startMin: Int, endMin: Int, color: Color) {
                    val s = (startMin.coerceIn(0, 1439) / 1440f) * size.width
                    val e = (endMin.coerceIn(0, 1439) / 1440f) * size.width
                    val top = 4.dp.toPx()
                    val h = 14.dp.toPx()
                    if (e >= s) {
                        drawRoundRect(color, Offset(s, top), Size((e - s).coerceAtLeast(4f), h), CornerRadius(6f, 6f))
                    } else {
                        drawRoundRect(color, Offset(s, top), Size((size.width - s).coerceAtLeast(4f), h), CornerRadius(6f, 6f))
                        drawRoundRect(color, Offset(0f, top), Size(e.coerceAtLeast(4f), h), CornerRadius(6f, 6f))
                    }
                }

                drawCircadianBand(forecast.morningPeakStartMin, forecast.morningPeakEndMin, SleepPalette.OptimalGreen.copy(alpha = 0.75f))
                drawCircadianBand(forecast.afternoonDipStartMin, forecast.afternoonDipEndMin, SleepPalette.StarGold.copy(alpha = 0.75f))
                drawCircadianBand(forecast.eveningPeakStartMin, forecast.eveningPeakEndMin, SleepPalette.OptimalGreen.copy(alpha = 0.65f))
                drawCircadianBand(forecast.melatoninWindowStartMin, forecast.melatoninWindowEndMin, SleepPalette.StageRem.copy(alpha = 0.85f))

                val nowX = (nowMin / 1440f) * size.width
                drawLine(Color.White, Offset(nowX, 0f), Offset(nowX, size.height), strokeWidth = 2.dp.toPx())
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${stringResource(R.string.today_circadian_morning)}: ${formatClock(forecast.morningPeakStartMin)}–${formatClock(forecast.morningPeakEndMin)}",
                    color = SleepPalette.OptimalGreen,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = "${stringResource(R.string.today_circadian_dip)}: ${formatClock(forecast.afternoonDipStartMin)}–${formatClock(forecast.afternoonDipEndMin)}",
                    color = SleepPalette.StarGold,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${stringResource(R.string.today_circadian_evening)}: ${formatClock(forecast.eveningPeakStartMin)}–${formatClock(forecast.eveningPeakEndMin)}",
                    color = SleepPalette.OptimalGreen,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = "${stringResource(R.string.today_circadian_melatonin)}: ${formatClock(forecast.melatoninWindowStartMin)}–${formatClock(forecast.melatoninWindowEndMin)}",
                    color = SleepPalette.StageRem,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
internal fun NightOwlGuidanceCards(recommendation: BedtimeRecommendation) {
    val caffeine = recommendation.caffeineCutoffMinutesOfDay
    val light = recommendation.lightGuidance
    val nap = recommendation.strategicNap
    val repay = recommendation.repaymentPlanDays

    if (caffeine != null || light != null) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.WbSunny, contentDescription = null, tint = SleepPalette.StarGold)
                    Text(
                        text = stringResource(R.string.today_guidance_title),
                        color = SleepPalette.OnBackground,
                        fontWeight = FontWeight.Bold
                    )
                }
                caffeine?.let {
                    Text(
                        text = "• ${stringResource(R.string.today_caffeine_cutoff, formatClock(it))}",
                        color = SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                light?.let {
                    Text(
                        text = "• ${stringResource(R.string.today_light_avoid, formatClock(it.avoidBrightLightStartMin))}",
                        color = SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "• ${stringResource(R.string.today_light_seek, formatClock(it.seekBrightLightStartMin), formatClock(it.seekBrightLightEndMin))}",
                        color = SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    nap?.let { advice ->
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, SleepPalette.StarGold.copy(alpha = 0.28f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Coffee, contentDescription = null, tint = SleepPalette.StarGold)
                    Text(
                        text = stringResource(R.string.today_strategic_nap_title, advice.recommendedDurationMin),
                        color = SleepPalette.OnBackground,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = stringResource(
                        R.string.today_strategic_nap_window,
                        formatClock(advice.windowStartMin),
                        formatClock(advice.windowEndMin)
                    ),
                    color = SleepPalette.StarGold,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = stringResource(R.string.today_strategic_nap_cutoff, formatClock(advice.cutoffBeforeBedMin)),
                    color = if (advice.isTooCloseToBedtime) SleepPalette.WarningAmber else SleepPalette.OnBackgroundMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }

    if (repay.isNotEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, SleepPalette.OptimalGreen.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.today_repayment_title),
                    color = SleepPalette.OnBackground,
                    fontWeight = FontWeight.Bold
                )
                repay.take(4).forEach { step ->
                    Text(
                        text = "• " + stringResource(
                            R.string.today_repayment_step,
                            step.dayIndex,
                            step.extraSleepMinutes,
                            step.expectedDebtAfterMin / 60,
                            step.expectedDebtAfterMin % 60
                        ),
                        color = SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

internal fun formatClock(minutesOfDay: Int): String {
    val m = ((minutesOfDay % 1440) + 1440) % 1440
    return String.format(Locale.getDefault(), "%02d:%02d", m / 60, m % 60)
}
