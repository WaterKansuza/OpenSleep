package org.opensleep.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.opensleep.app.R
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.ui.theme.SleepPalette

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NightOwlSettingsSection(
    prefs: UserPreferencesState,
    onSelectChronotypeMode: (String) -> Unit,
    onOpenQuiz: () -> Unit,
    onToggleAnchorSleep: (Boolean) -> Unit,
    onPickAnchorTime: () -> Unit,
    onToggleCaffeineReminder: (Boolean) -> Unit,
    onSelectCaffeineHours: (Int) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SleepPalette.SurfaceCard),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(R.string.settings_night_owl_title),
                color = SleepPalette.OnBackground,
                fontWeight = FontWeight.Bold
            )

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_chronotype_label),
                    color = SleepPalette.OnBackgroundMuted,
                    style = MaterialTheme.typography.labelMedium
                )
                TextButton(onClick = onOpenQuiz) {
                    Text(stringResource(R.string.settings_chronotype_quiz_btn), color = SleepPalette.StageRem)
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    "AUTO" to "Tự suy ra (14 ngày)",
                    "EARLY" to "Sớm",
                    "INTERMEDIATE" to "Trung gian",
                    "LATE" to "Muộn",
                    "NIGHT_OWL" to "Cú đêm"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = prefs.chronotypeMode == key,
                        onClick = { onSelectChronotypeMode(key) },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_anchor_title), color = SleepPalette.OnBackground)
                    Text(
                        text = stringResource(R.string.settings_anchor_subtitle),
                        color = SleepPalette.OnBackgroundMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Switch(checked = prefs.anchorSleepEnabled, onCheckedChange = onToggleAnchorSleep)
            }

            if (prefs.anchorSleepEnabled) {
                val anchorEndHour = (prefs.anchorStartHour + 4) % 24
                Surface(
                    onClick = onPickAnchorTime,
                    color = SleepPalette.BackgroundCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Khung 4h lõi", color = SleepPalette.OnBackground)
                        Text(
                            text = String.format(
                                LocalLocale.current.platformLocale,
                                "%02d:%02d – %02d:%02d",
                                prefs.anchorStartHour,
                                prefs.anchorStartMinute,
                                anchorEndHour,
                                prefs.anchorStartMinute
                            ),
                            color = SleepPalette.StageRem,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_caffeine_title), color = SleepPalette.OnBackground, modifier = Modifier.weight(1f))
                Switch(checked = prefs.caffeineReminderEnabled, onCheckedChange = onToggleCaffeineReminder)
            }
            if (prefs.caffeineReminderEnabled) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 8, 10).forEach { hrs ->
                        FilterChip(
                            selected = prefs.caffeineCutoffHoursBeforeBed == hrs,
                            onClick = { onSelectCaffeineHours(hrs) },
                            label = { Text("-${hrs}h") }
                        )
                    }
                }
            }
        }
    }
}
