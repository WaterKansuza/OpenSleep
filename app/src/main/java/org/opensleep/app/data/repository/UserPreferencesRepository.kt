package org.opensleep.app.data.repository

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private val Context.openSleepDataStore by preferencesDataStore(name = "opensleep_prefs")

data class UserPreferencesState(
    val weekdayWakeHour: Int = 6,
    val weekdayWakeMinute: Int = 45,
    val weekendScheduleEnabled: Boolean = true,
    val restDaysBitmask: Int = DEFAULT_REST_DAYS_BITMASK,
    val weekendWakeHour: Int = 7,
    val weekendWakeMinute: Int = 30,
    val customBedtimeEnabled: Boolean = false,
    val customBedtimeHour: Int = 22,
    val customBedtimeMinute: Int = 30,
    val defaultUseAlarm: Boolean = true,
    val smartWakeEnabled: Boolean = true,
    val optionalCheckInEnabled: Boolean = false,
    val defaultLatencyFallbackMin: Int = 15,
    val fontKey: String = "sans",
    val soundClassificationEnabled: Boolean = true,
    val soundRetentionDays: Int = 30,
    val bedtimeReminderEnabled: Boolean = false,
    val autoCheckUpdatesEnabled: Boolean = false,
    val dismissedUpdateTag: String? = null,
    val dismissedWarningEpochs: Map<String, Long> = emptyMap(),
    val powerNapDurationMinutes: Int = 20,
    val alarmRingtoneUri: String? = null,
    val alarmRingtoneTitle: String? = null,
    val sonarExperimentalEnabled: Boolean = false,
    val chronotypeMode: String = "AUTO",
    val chronotypeQuizScore: Int? = null,
    val anchorSleepEnabled: Boolean = false,
    val anchorStartHour: Int = 3,
    val anchorStartMinute: Int = 0,
    val caffeineReminderEnabled: Boolean = false,
    val caffeineCutoffHoursBeforeBed: Int = 8,
    val windDownLeadMinutes: Int = 45,
    val workNightEnabled: Boolean = false,
    val workNightEndHour: Int = 2,
    val workNightEndMinute: Int = 0
) {
    companion object {
        // Bit 0 = Thứ 2 ... Bit 5 = Thứ 7, Bit 6 = Chủ nhật
        const val DEFAULT_REST_DAYS_BITMASK = (1 shl 5) or (1 shl 6)
    }
}

interface UserPreferencesSource {
    val preferencesFlow: Flow<UserPreferencesState>
    suspend fun getSnapshot(): UserPreferencesState
}

@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : UserPreferencesSource {
    private object Keys {
        val WEEKDAY_WAKE_HOUR = intPreferencesKey("weekday_wake_hour")
        val WEEKDAY_WAKE_MINUTE = intPreferencesKey("weekday_wake_minute")
        val WEEKEND_ENABLED = booleanPreferencesKey("weekend_schedule_enabled")
        val REST_DAYS_BITMASK = intPreferencesKey("rest_days_bitmask")
        val WEEKEND_WAKE_HOUR = intPreferencesKey("weekend_wake_hour")
        val WEEKEND_WAKE_MINUTE = intPreferencesKey("weekend_wake_minute")
        val CUSTOM_BEDTIME_ENABLED = booleanPreferencesKey("custom_bedtime_enabled")
        val CUSTOM_BEDTIME_HOUR = intPreferencesKey("custom_bedtime_hour")
        val CUSTOM_BEDTIME_MINUTE = intPreferencesKey("custom_bedtime_minute")
        val DEFAULT_USE_ALARM = booleanPreferencesKey("default_use_alarm")
        val SMART_WAKE_ENABLED = booleanPreferencesKey("smart_wake_enabled")
        val OPTIONAL_CHECKIN_ENABLED = booleanPreferencesKey("optional_checkin_enabled")
        val DEFAULT_LATENCY_MIN = intPreferencesKey("default_latency_fallback_min")
        val FONT_KEY = stringPreferencesKey("font_key")
        val SOUND_CLASSIFICATION_ENABLED = booleanPreferencesKey("sound_classification_enabled")
        val SOUND_RETENTION_DAYS = intPreferencesKey("sound_retention_days")
        val BEDTIME_REMINDER_ENABLED = booleanPreferencesKey("bedtime_reminder_enabled")
        val AUTO_CHECK_UPDATES_ENABLED = booleanPreferencesKey("auto_check_updates_enabled")
        val DISMISSED_UPDATE_TAG = stringPreferencesKey("dismissed_update_tag")
        val DEMO_SESSION_IDS = stringSetPreferencesKey("demo_session_ids")
        val DISMISSED_WARNINGS = stringSetPreferencesKey("dismissed_warnings")
        val POWER_NAP_DURATION_MINUTES = intPreferencesKey("power_nap_duration_minutes")
        val ALARM_RINGTONE_URI = stringPreferencesKey("alarm_ringtone_uri")
        val ALARM_RINGTONE_TITLE = stringPreferencesKey("alarm_ringtone_title")
        val SONAR_EXPERIMENTAL_ENABLED = booleanPreferencesKey("sonar_experimental_enabled")
        val CHRONOTYPE_MODE = stringPreferencesKey("chronotype_mode")
        val CHRONOTYPE_QUIZ_SCORE = intPreferencesKey("chronotype_quiz_score")
        val ANCHOR_SLEEP_ENABLED = booleanPreferencesKey("anchor_sleep_enabled")
        val ANCHOR_START_HOUR = intPreferencesKey("anchor_start_hour")
        val ANCHOR_START_MINUTE = intPreferencesKey("anchor_start_minute")
        val CAFFEINE_REMINDER_ENABLED = booleanPreferencesKey("caffeine_reminder_enabled")
        val CAFFEINE_CUTOFF_HOURS = intPreferencesKey("caffeine_cutoff_hours")
        val WIND_DOWN_LEAD_MINUTES = intPreferencesKey("wind_down_lead_minutes")
        val WORK_NIGHT_ENABLED = booleanPreferencesKey("work_night_enabled")
        val WORK_NIGHT_END_HOUR = intPreferencesKey("work_night_end_hour")
        val WORK_NIGHT_END_MINUTE = intPreferencesKey("work_night_end_minute")
    }

    override val preferencesFlow: Flow<UserPreferencesState> = context.openSleepDataStore.data.map { prefs ->
        prefs.toState()
    }

    override suspend fun getSnapshot(): UserPreferencesState =
        context.openSleepDataStore.data.first().toState()

    suspend fun setWeekdayWakeTime(hour: Int, minute: Int) {
        context.openSleepDataStore.edit {
            it[Keys.WEEKDAY_WAKE_HOUR] = hour.coerceIn(0, 23)
            it[Keys.WEEKDAY_WAKE_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setWeekendSchedule(enabled: Boolean, hour: Int? = null, minute: Int? = null) {
        context.openSleepDataStore.edit {
            it[Keys.WEEKEND_ENABLED] = enabled
            if (hour != null) it[Keys.WEEKEND_WAKE_HOUR] = hour.coerceIn(0, 23)
            if (minute != null) it[Keys.WEEKEND_WAKE_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setRestDaysBitmask(bitmask: Int) {
        context.openSleepDataStore.edit {
            it[Keys.REST_DAYS_BITMASK] = bitmask and 0b1111111
        }
    }

    suspend fun setCustomBedtime(hour: Int, minute: Int) {
        context.openSleepDataStore.edit {
            it[Keys.CUSTOM_BEDTIME_ENABLED] = true
            it[Keys.CUSTOM_BEDTIME_HOUR] = hour.coerceIn(0, 23)
            it[Keys.CUSTOM_BEDTIME_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun clearCustomBedtime() {
        context.openSleepDataStore.edit {
            it[Keys.CUSTOM_BEDTIME_ENABLED] = false
        }
    }

    suspend fun setDefaultSleepMode(useAlarm: Boolean, smartWakeEnabled: Boolean) {
        context.openSleepDataStore.edit {
            it[Keys.DEFAULT_USE_ALARM] = useAlarm
            it[Keys.SMART_WAKE_ENABLED] = smartWakeEnabled
        }
    }

    suspend fun setOptionalCheckInEnabled(enabled: Boolean) {
        context.openSleepDataStore.edit {
            it[Keys.OPTIONAL_CHECKIN_ENABLED] = enabled
        }
    }

    suspend fun setDefaultLatencyFallbackMin(minutes: Int) {
        context.openSleepDataStore.edit {
            it[Keys.DEFAULT_LATENCY_MIN] = minutes.coerceIn(5, 45)
        }
    }

    suspend fun setFontKey(fontKey: String) {
        context.openSleepDataStore.edit {
            it[Keys.FONT_KEY] = fontKey
        }
    }

    suspend fun setSoundClassificationEnabled(enabled: Boolean) {
        context.openSleepDataStore.edit {
            it[Keys.SOUND_CLASSIFICATION_ENABLED] = enabled
        }
    }

    suspend fun setSoundRetentionDays(days: Int) {
        context.openSleepDataStore.edit {
            it[Keys.SOUND_RETENTION_DAYS] = days.coerceAtLeast(0)
        }
    }

    suspend fun setBedtimeReminderEnabled(enabled: Boolean) {
        context.openSleepDataStore.edit {
            it[Keys.BEDTIME_REMINDER_ENABLED] = enabled
        }
    }

    suspend fun setAutoCheckUpdatesEnabled(enabled: Boolean) {
        context.openSleepDataStore.edit {
            it[Keys.AUTO_CHECK_UPDATES_ENABLED] = enabled
        }
    }

    suspend fun setDismissedUpdateTag(tag: String?) {
        context.openSleepDataStore.edit {
            if (tag.isNullOrBlank()) {
                it.remove(Keys.DISMISSED_UPDATE_TAG)
            } else {
                it[Keys.DISMISSED_UPDATE_TAG] = tag
            }
        }
    }

    /**
     * One-time migration helper: consumes legacy demo_session_ids from DataStore
     * so SleepRecordStore can backfill SleepSessionEntity.isDemo in Room.
     */
    suspend fun consumeLegacyDemoSessionIds(): Set<Long> {
        var ids = emptySet<Long>()
        context.openSleepDataStore.edit { prefs ->
            val raw = prefs[Keys.DEMO_SESSION_IDS]
            if (!raw.isNullOrEmpty()) {
                ids = raw.mapNotNull { it.toLongOrNull() }.toSet()
                prefs.remove(Keys.DEMO_SESSION_IDS)
            }
        }
        return ids
    }

    suspend fun setPowerNapDuration(minutes: Int) {
        context.openSleepDataStore.edit {
            it[Keys.POWER_NAP_DURATION_MINUTES] = minutes.coerceIn(10, 60)
        }
    }

    suspend fun setAlarmRingtone(uri: String?, title: String?) {
        context.openSleepDataStore.edit {
            if (uri != null) it[Keys.ALARM_RINGTONE_URI] = uri else it.remove(Keys.ALARM_RINGTONE_URI)
            if (title != null) it[Keys.ALARM_RINGTONE_TITLE] = title else it.remove(Keys.ALARM_RINGTONE_TITLE)
        }
    }

    suspend fun setSonarExperimentalEnabled(enabled: Boolean) {
        context.openSleepDataStore.edit {
            it[Keys.SONAR_EXPERIMENTAL_ENABLED] = enabled
        }
    }

    suspend fun setChronotypeMode(mode: String) {
        context.openSleepDataStore.edit {
            it[Keys.CHRONOTYPE_MODE] = mode
        }
    }

    suspend fun setChronotypeQuizResult(mode: String, score: Int) {
        context.openSleepDataStore.edit {
            it[Keys.CHRONOTYPE_MODE] = mode
            it[Keys.CHRONOTYPE_QUIZ_SCORE] = score
        }
    }

    suspend fun setAnchorSleep(enabled: Boolean, hour: Int? = null, minute: Int? = null) {
        context.openSleepDataStore.edit {
            it[Keys.ANCHOR_SLEEP_ENABLED] = enabled
            if (hour != null) it[Keys.ANCHOR_START_HOUR] = hour.coerceIn(0, 23)
            if (minute != null) it[Keys.ANCHOR_START_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setCaffeineReminder(enabled: Boolean, cutoffHours: Int? = null) {
        context.openSleepDataStore.edit {
            it[Keys.CAFFEINE_REMINDER_ENABLED] = enabled
            if (cutoffHours != null) it[Keys.CAFFEINE_CUTOFF_HOURS] = cutoffHours.coerceIn(4, 12)
        }
    }

    suspend fun setWindDownLeadMinutes(minutes: Int) {
        context.openSleepDataStore.edit {
            it[Keys.WIND_DOWN_LEAD_MINUTES] = minutes.coerceIn(30, 60)
        }
    }

    suspend fun setWorkNight(enabled: Boolean, endHour: Int? = null, endMinute: Int? = null) {
        context.openSleepDataStore.edit {
            it[Keys.WORK_NIGHT_ENABLED] = enabled
            if (endHour != null) it[Keys.WORK_NIGHT_END_HOUR] = endHour.coerceIn(0, 23)
            if (endMinute != null) it[Keys.WORK_NIGHT_END_MINUTE] = endMinute.coerceIn(0, 59)
        }
    }

    suspend fun applyBackupPreferences(state: UserPreferencesState) {
        context.openSleepDataStore.edit {
            it[Keys.WEEKDAY_WAKE_HOUR] = state.weekdayWakeHour.coerceIn(0, 23)
            it[Keys.WEEKDAY_WAKE_MINUTE] = state.weekdayWakeMinute.coerceIn(0, 59)
            it[Keys.WEEKEND_ENABLED] = state.weekendScheduleEnabled
            it[Keys.REST_DAYS_BITMASK] = state.restDaysBitmask and 0b1111111
            it[Keys.WEEKEND_WAKE_HOUR] = state.weekendWakeHour.coerceIn(0, 23)
            it[Keys.WEEKEND_WAKE_MINUTE] = state.weekendWakeMinute.coerceIn(0, 59)
            it[Keys.CUSTOM_BEDTIME_ENABLED] = state.customBedtimeEnabled
            it[Keys.CUSTOM_BEDTIME_HOUR] = state.customBedtimeHour.coerceIn(0, 23)
            it[Keys.CUSTOM_BEDTIME_MINUTE] = state.customBedtimeMinute.coerceIn(0, 59)
            it[Keys.DEFAULT_USE_ALARM] = state.defaultUseAlarm
            it[Keys.SMART_WAKE_ENABLED] = state.smartWakeEnabled
            it[Keys.OPTIONAL_CHECKIN_ENABLED] = state.optionalCheckInEnabled
            it[Keys.DEFAULT_LATENCY_MIN] = state.defaultLatencyFallbackMin.coerceIn(5, 45)
            it[Keys.FONT_KEY] = state.fontKey
            it[Keys.SOUND_CLASSIFICATION_ENABLED] = state.soundClassificationEnabled
            it[Keys.SOUND_RETENTION_DAYS] = state.soundRetentionDays.coerceAtLeast(0)
            it[Keys.BEDTIME_REMINDER_ENABLED] = state.bedtimeReminderEnabled
            it[Keys.POWER_NAP_DURATION_MINUTES] = state.powerNapDurationMinutes.coerceIn(10, 60)
            it[Keys.CHRONOTYPE_MODE] = state.chronotypeMode
            if (state.chronotypeQuizScore != null) {
                it[Keys.CHRONOTYPE_QUIZ_SCORE] = state.chronotypeQuizScore
            } else {
                it.remove(Keys.CHRONOTYPE_QUIZ_SCORE)
            }
            it[Keys.ANCHOR_SLEEP_ENABLED] = state.anchorSleepEnabled
            it[Keys.ANCHOR_START_HOUR] = state.anchorStartHour.coerceIn(0, 23)
            it[Keys.ANCHOR_START_MINUTE] = state.anchorStartMinute.coerceIn(0, 59)
            it[Keys.CAFFEINE_REMINDER_ENABLED] = state.caffeineReminderEnabled
            it[Keys.CAFFEINE_CUTOFF_HOURS] = state.caffeineCutoffHoursBeforeBed.coerceIn(4, 12)
            it[Keys.WIND_DOWN_LEAD_MINUTES] = state.windDownLeadMinutes.coerceIn(30, 60)
            it[Keys.WORK_NIGHT_ENABLED] = state.workNightEnabled
            it[Keys.WORK_NIGHT_END_HOUR] = state.workNightEndHour.coerceIn(0, 23)
            it[Keys.WORK_NIGHT_END_MINUTE] = state.workNightEndMinute.coerceIn(0, 59)
        }
    }

    suspend fun dismissWarning(warningKey: String, epochDay: Long = LocalDate.now().toEpochDay()) {
        context.openSleepDataStore.edit {
            val current = (it[Keys.DISMISSED_WARNINGS] ?: emptySet())
                .filterNot { entry -> entry.startsWith("${warningKey}|") }
                .toSet()
            it[Keys.DISMISSED_WARNINGS] = current + "${warningKey}|${epochDay}"
        }
    }

    private fun Preferences.toState(): UserPreferencesState {
        val dismissed = (this[Keys.DISMISSED_WARNINGS] ?: emptySet())
            .mapNotNull { raw ->
                val parts = raw.split("|")
                val day = parts.getOrNull(1)?.toLongOrNull()
                if (parts.isNotEmpty() && day != null) parts[0] to day else null
            }
            .toMap()

        return UserPreferencesState(
            weekdayWakeHour = this[Keys.WEEKDAY_WAKE_HOUR] ?: 6,
            weekdayWakeMinute = this[Keys.WEEKDAY_WAKE_MINUTE] ?: 45,
            weekendScheduleEnabled = this[Keys.WEEKEND_ENABLED] ?: true,
            restDaysBitmask = this[Keys.REST_DAYS_BITMASK] ?: UserPreferencesState.DEFAULT_REST_DAYS_BITMASK,
            weekendWakeHour = this[Keys.WEEKEND_WAKE_HOUR] ?: 7,
            weekendWakeMinute = this[Keys.WEEKEND_WAKE_MINUTE] ?: 30,
            customBedtimeEnabled = this[Keys.CUSTOM_BEDTIME_ENABLED] ?: false,
            customBedtimeHour = this[Keys.CUSTOM_BEDTIME_HOUR] ?: 22,
            customBedtimeMinute = this[Keys.CUSTOM_BEDTIME_MINUTE] ?: 30,
            defaultUseAlarm = this[Keys.DEFAULT_USE_ALARM] ?: true,
            smartWakeEnabled = this[Keys.SMART_WAKE_ENABLED] ?: true,
            optionalCheckInEnabled = this[Keys.OPTIONAL_CHECKIN_ENABLED] ?: false,
            defaultLatencyFallbackMin = this[Keys.DEFAULT_LATENCY_MIN] ?: 15,
            fontKey = this[Keys.FONT_KEY] ?: "sans",
            soundClassificationEnabled = this[Keys.SOUND_CLASSIFICATION_ENABLED] ?: true,
            soundRetentionDays = this[Keys.SOUND_RETENTION_DAYS] ?: 30,
            bedtimeReminderEnabled = this[Keys.BEDTIME_REMINDER_ENABLED] ?: false,
            autoCheckUpdatesEnabled = this[Keys.AUTO_CHECK_UPDATES_ENABLED] ?: false,
            dismissedUpdateTag = this[Keys.DISMISSED_UPDATE_TAG],
            dismissedWarningEpochs = dismissed,
            powerNapDurationMinutes = this[Keys.POWER_NAP_DURATION_MINUTES] ?: 20,
            alarmRingtoneUri = this[Keys.ALARM_RINGTONE_URI],
            alarmRingtoneTitle = this[Keys.ALARM_RINGTONE_TITLE],
            sonarExperimentalEnabled = this[Keys.SONAR_EXPERIMENTAL_ENABLED] ?: false,
            chronotypeMode = this[Keys.CHRONOTYPE_MODE] ?: "AUTO",
            chronotypeQuizScore = this[Keys.CHRONOTYPE_QUIZ_SCORE],
            anchorSleepEnabled = this[Keys.ANCHOR_SLEEP_ENABLED] ?: false,
            anchorStartHour = this[Keys.ANCHOR_START_HOUR] ?: 3,
            anchorStartMinute = this[Keys.ANCHOR_START_MINUTE] ?: 0,
            caffeineReminderEnabled = this[Keys.CAFFEINE_REMINDER_ENABLED] ?: false,
            caffeineCutoffHoursBeforeBed = this[Keys.CAFFEINE_CUTOFF_HOURS] ?: 8,
            windDownLeadMinutes = this[Keys.WIND_DOWN_LEAD_MINUTES] ?: 45,
            workNightEnabled = this[Keys.WORK_NIGHT_ENABLED] ?: false,
            workNightEndHour = this[Keys.WORK_NIGHT_END_HOUR] ?: 2,
            workNightEndMinute = this[Keys.WORK_NIGHT_END_MINUTE] ?: 0
        )
    }
}