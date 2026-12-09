package org.opensleep.app.core.util

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.opensleep.app.data.local.db.AgeGroup
import org.opensleep.app.data.local.db.NoteImpactType
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.SleepStage
import org.opensleep.app.data.local.db.SoundCategory
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.local.db.entity.DreamJournalEntity
import org.opensleep.app.data.local.db.entity.MoodEntryEntity
import org.opensleep.app.data.local.db.entity.SleepEpochEntity
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.data.local.db.entity.SoundEventEntity
import org.opensleep.app.data.repository.BackupProfileData
import org.opensleep.app.data.repository.BackupRecordSnapshot
import org.opensleep.app.data.repository.BackupSessionBundle
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesRepository
import org.opensleep.app.data.repository.UserPreferencesState
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackupEpochDto(
    val timestampMs: Long,
    val stage: SleepStage,
    val motionIntensity: Float,
    val breathingRateBpm: Float? = null,
    val confidence: Float = 1.0f
)

@Serializable
data class BackupSoundEventDto(
    val offsetSeconds: Int,
    val durationSeconds: Int,
    val category: SoundCategory,
    val confidence: Float,
    val decibelPeak: Float
)

@Serializable
data class BackupMoodDto(
    val dateEpochDay: Long,
    val morningEnergyScore: Int,
    val moodLabel: String,
    val createdAtMs: Long
)

@Serializable
data class BackupDreamDto(
    val dateEpochDay: Long,
    val content: String,
    val tagsBitmask: Int = 0,
    val createdAtMs: Long
)

@Serializable
data class BackupSleepNoteDto(
    val name: String,
    val iconKey: String,
    val impactType: NoteImpactType = NoteImpactType.NEUTRAL,
    val isDefault: Boolean = false,
    val displayOrder: Int = 0
)

@Serializable
data class BackupAlarmDto(
    val label: String = "Báo thức",
    val hour: Int,
    val minute: Int,
    val daysOfWeekBitmask: Int = 0,
    val isEnabled: Boolean = true,
    val smartWindowMinutes: Int = 30,
    val debtAwareOverride: Boolean = true,
    val ringtoneUri: String? = null,
    val gentleFadeSeconds: Int = 60,
    val snoozeGestureEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true
)

@Serializable
data class BackupPreferencesDto(
    val weekdayWakeHour: Int = 6,
    val weekdayWakeMinute: Int = 45,
    val weekendScheduleEnabled: Boolean = true,
    val restDaysBitmask: Int = UserPreferencesState.DEFAULT_REST_DAYS_BITMASK,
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
    val powerNapDurationMinutes: Int = 20,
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
)

@Serializable
data class BackupPayload(
    val schemaVersion: Int = 4,
    val exportedAtMs: Long,
    val ageGroup: AgeGroup,
    val targetSleepNeedMinutes: Int,
    val calibratedSleepNeedMinutes: Int,
    val autoCalibrateEnabled: Boolean,
    val typicalWakeMinutesOfDay: Int,
    val sessions: List<BackupSessionDto>,
    val sleepNotes: List<BackupSleepNoteDto> = emptyList(),
    val alarms: List<BackupAlarmDto> = emptyList(),
    val preferences: BackupPreferencesDto? = null
)

@Serializable
data class BackupSessionDto(
    val referenceDateEpochDay: Long,
    val sessionType: SessionType,
    val trackingMode: TrackingMode,
    val wakeMode: WakeMode = WakeMode.NATURAL_NO_ALARM,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val asleepTimeMs: Long,
    val wakeUpTimeMs: Long,
    val zoneOffsetSeconds: Int,
    val awakeDurationMs: Long,
    val sleepDurationMs: Long,
    val lightSleepMs: Long,
    val deepSleepMs: Long,
    val remSleepMs: Long,
    val microAwakeningsCount: Int,
    val sleepQualityFactor: Float,
    val sleepRating: Int? = null,
    val epochs: List<BackupEpochDto> = emptyList(),
    val soundEvents: List<BackupSoundEventDto> = emptyList(),
    val mood: BackupMoodDto? = null,
    val dream: BackupDreamDto? = null,
    val noteNames: List<String> = emptyList()
)

@Serializable
data class EncryptedBackupEnvelope(
    val format: String = ENCRYPTED_FORMAT_ID,
    val iterations: Int = PBKDF2_ITERATIONS,
    val saltBase64: String,
    val ivBase64: String,
    val cipherBase64: String
) {
    companion object {
        const val ENCRYPTED_FORMAT_ID = "OPEN_SLEEP_ENC_V1"
        const val PBKDF2_ITERATIONS = 120_000
    }
}

@Singleton
class LocalBackupManager(
    private val context: Context?,
    private val sleepRecordRepository: SleepRecordRepository,
    private val prefsReader: suspend () -> UserPreferencesState,
    private val prefsWriter: suspend (UserPreferencesState) -> Unit
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        sleepRecordRepository: SleepRecordRepository,
        userPreferencesRepository: UserPreferencesRepository
    ) : this(
        context = context,
        sleepRecordRepository = sleepRecordRepository,
        prefsReader = { userPreferencesRepository.getSnapshot() },
        prefsWriter = { state -> userPreferencesRepository.applyBackupPreferences(state) }
    )

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportToUri(targetUri: Uri, passphrase: String? = null): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = requireNotNull(context) { "Android Context required for URI export" }
            val snapshot = sleepRecordRepository.readRealBackupSnapshot()
            val prefs = prefsReader()
            val payload = buildBackupPayload(snapshot, prefs, System.currentTimeMillis())

            val outputText = serializePayload(payload, passphrase)

            ctx.contentResolver.openOutputStream(targetUri)?.use { os ->
                os.write(outputText.toByteArray(Charsets.UTF_8))
            } ?: error("Không thể mở tệp đích để ghi")

            payload.sessions.size
        }
    }

    internal fun serializePayload(payload: BackupPayload, passphrase: String? = null): String {
        val plainJson = json.encodeToString(payload)
        return if (!passphrase.isNullOrBlank()) {
            json.encodeToString(encryptPayload(plainJson, passphrase))
        } else {
            plainJson
        }
    }

    internal suspend fun importSerializedBackup(raw: String, passphrase: String? = null): Int {
        val plainJson = if (raw.contains(EncryptedBackupEnvelope.ENCRYPTED_FORMAT_ID)) {
            val envelope = json.decodeFromString<EncryptedBackupEnvelope>(raw)
            val pw = passphrase?.takeIf { it.isNotBlank() }
                ?: error("Tệp sao lưu đã mã hóa — vui lòng nhập mật khẩu để mở.")
            decryptPayload(envelope, pw)
        } else {
            raw
        }
        return importPlainJson(plainJson)
    }

    internal fun buildBackupPayload(
        snapshot: BackupRecordSnapshot,
        prefs: UserPreferencesState = UserPreferencesState(),
        exportedAtMs: Long
    ): BackupPayload {
        val profile = snapshot.profile
        val sessionDtos = snapshot.sessions.map { bundle ->
            val s = bundle.session
            BackupSessionDto(
                referenceDateEpochDay = s.referenceDateEpochDay,
                sessionType = s.sessionType,
                trackingMode = s.trackingMode,
                wakeMode = s.wakeMode,
                startTimeMs = s.startTimeMs,
                endTimeMs = s.endTimeMs,
                asleepTimeMs = s.asleepTimeMs,
                wakeUpTimeMs = s.wakeUpTimeMs,
                zoneOffsetSeconds = s.zoneOffsetSeconds,
                awakeDurationMs = s.awakeDurationMs,
                sleepDurationMs = s.sleepDurationMs,
                lightSleepMs = s.lightSleepMs,
                deepSleepMs = s.deepSleepMs,
                remSleepMs = s.remSleepMs,
                microAwakeningsCount = s.microAwakeningsCount,
                sleepQualityFactor = s.sleepQualityFactor,
                sleepRating = s.sleepRating,
                epochs = bundle.epochs.map { ep ->
                    BackupEpochDto(ep.timestampMs, ep.stage, ep.motionIntensity, ep.breathingRateBpm, ep.confidence)
                },
                soundEvents = bundle.soundEvents.map { ev ->
                    BackupSoundEventDto(ev.offsetSeconds, ev.durationSeconds, ev.category, ev.confidence, ev.decibelPeak)
                },
                mood = bundle.mood?.let { m ->
                    BackupMoodDto(m.dateEpochDay, m.morningEnergyScore, m.moodLabel, m.createdAtMs)
                },
                dream = bundle.dream?.let { d ->
                    BackupDreamDto(d.dateEpochDay, d.content, d.tagsBitmask, d.createdAtMs)
                },
                noteNames = bundle.noteNames
            )
        }
        return BackupPayload(
            schemaVersion = 4,
            exportedAtMs = exportedAtMs,
            ageGroup = profile.ageGroup,
            targetSleepNeedMinutes = profile.targetSleepNeedMinutes,
            calibratedSleepNeedMinutes = profile.calibratedSleepNeedMinutes,
            autoCalibrateEnabled = profile.autoCalibrateEnabled,
            typicalWakeMinutesOfDay = profile.typicalWakeMinutesOfDay,
            sessions = sessionDtos,
            sleepNotes = snapshot.notes.map { n ->
                BackupSleepNoteDto(n.name, n.iconKey, n.impactType, n.isDefault, n.displayOrder)
            },
            alarms = snapshot.alarms.map { a ->
                BackupAlarmDto(
                    label = a.label,
                    hour = a.hour,
                    minute = a.minute,
                    daysOfWeekBitmask = a.daysOfWeekBitmask,
                    isEnabled = a.isEnabled,
                    smartWindowMinutes = a.smartWindowMinutes,
                    debtAwareOverride = a.debtAwareOverride,
                    ringtoneUri = a.ringtoneUri,
                    gentleFadeSeconds = a.gentleFadeSeconds,
                    snoozeGestureEnabled = a.snoozeGestureEnabled,
                    vibrateEnabled = a.vibrateEnabled
                )
            },
            preferences = BackupPreferencesDto(
                weekdayWakeHour = prefs.weekdayWakeHour,
                weekdayWakeMinute = prefs.weekdayWakeMinute,
                weekendScheduleEnabled = prefs.weekendScheduleEnabled,
                restDaysBitmask = prefs.restDaysBitmask,
                weekendWakeHour = prefs.weekendWakeHour,
                weekendWakeMinute = prefs.weekendWakeMinute,
                customBedtimeEnabled = prefs.customBedtimeEnabled,
                customBedtimeHour = prefs.customBedtimeHour,
                customBedtimeMinute = prefs.customBedtimeMinute,
                defaultUseAlarm = prefs.defaultUseAlarm,
                smartWakeEnabled = prefs.smartWakeEnabled,
                optionalCheckInEnabled = prefs.optionalCheckInEnabled,
                defaultLatencyFallbackMin = prefs.defaultLatencyFallbackMin,
                fontKey = prefs.fontKey,
                soundClassificationEnabled = prefs.soundClassificationEnabled,
                soundRetentionDays = prefs.soundRetentionDays,
                bedtimeReminderEnabled = prefs.bedtimeReminderEnabled,
                powerNapDurationMinutes = prefs.powerNapDurationMinutes,
                chronotypeMode = prefs.chronotypeMode,
                chronotypeQuizScore = prefs.chronotypeQuizScore,
                anchorSleepEnabled = prefs.anchorSleepEnabled,
                anchorStartHour = prefs.anchorStartHour,
                anchorStartMinute = prefs.anchorStartMinute,
                caffeineReminderEnabled = prefs.caffeineReminderEnabled,
                caffeineCutoffHoursBeforeBed = prefs.caffeineCutoffHoursBeforeBed,
                windDownLeadMinutes = prefs.windDownLeadMinutes,
                workNightEnabled = prefs.workNightEnabled,
                workNightEndHour = prefs.workNightEndHour,
                workNightEndMinute = prefs.workNightEndMinute
            )
        )
    }

    suspend fun isEncryptedBackup(sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = context ?: return@runCatching false
            val raw = ctx.contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use {
                it.readText()
            } ?: return@runCatching false
            raw.contains(EncryptedBackupEnvelope.ENCRYPTED_FORMAT_ID)
        }.getOrDefault(false)
    }

    suspend fun importFromUri(sourceUri: Uri, passphrase: String? = null): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = requireNotNull(context) { "Android Context required for URI import" }
            val raw = ctx.contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use {
                it.readText()
            } ?: error("Không thể đọc tệp sao lưu")

            importSerializedBackup(raw, passphrase)
        }
    }

    internal suspend fun importPlainJson(plainJson: String): Int {
        val payload = json.decodeFromString<BackupPayload>(plainJson)
        val profileData = BackupProfileData(
            ageGroup = payload.ageGroup,
            targetSleepNeedMinutes = payload.targetSleepNeedMinutes,
            calibratedSleepNeedMinutes = payload.calibratedSleepNeedMinutes,
            autoCalibrateEnabled = payload.autoCalibrateEnabled,
            typicalWakeMinutesOfDay = payload.typicalWakeMinutesOfDay
        )
        val bundles = payload.sessions.map { dto ->
            BackupSessionBundle(
                session = SleepSessionEntity(
                    referenceDateEpochDay = dto.referenceDateEpochDay,
                    sessionType = dto.sessionType,
                    trackingMode = dto.trackingMode,
                    wakeMode = dto.wakeMode,
                    startTimeMs = dto.startTimeMs,
                    endTimeMs = dto.endTimeMs,
                    asleepTimeMs = dto.asleepTimeMs,
                    wakeUpTimeMs = dto.wakeUpTimeMs,
                    zoneOffsetSeconds = dto.zoneOffsetSeconds,
                    awakeDurationMs = dto.awakeDurationMs,
                    sleepDurationMs = dto.sleepDurationMs,
                    lightSleepMs = dto.lightSleepMs,
                    deepSleepMs = dto.deepSleepMs,
                    remSleepMs = dto.remSleepMs,
                    microAwakeningsCount = dto.microAwakeningsCount,
                    sleepQualityFactor = dto.sleepQualityFactor,
                    sleepRating = dto.sleepRating,
                    isIncomplete = false,
                    isDemo = false
                ),
                epochs = dto.epochs.map { ep ->
                    SleepEpochEntity(
                        sessionId = 0L,
                        timestampMs = ep.timestampMs,
                        stage = ep.stage,
                        motionIntensity = ep.motionIntensity,
                        breathingRateBpm = ep.breathingRateBpm,
                        confidence = ep.confidence
                    )
                },
                soundEvents = dto.soundEvents.map { ev ->
                    SoundEventEntity(
                        sessionId = 0L,
                        offsetSeconds = ev.offsetSeconds,
                        durationSeconds = ev.durationSeconds,
                        category = ev.category,
                        confidence = ev.confidence,
                        decibelPeak = ev.decibelPeak
                    )
                },
                mood = dto.mood?.let { m ->
                    MoodEntryEntity(
                        sessionId = 0L,
                        dateEpochDay = m.dateEpochDay,
                        morningEnergyScore = m.morningEnergyScore,
                        moodLabel = m.moodLabel,
                        createdAtMs = m.createdAtMs
                    )
                },
                dream = dto.dream?.let { d ->
                    DreamJournalEntity(
                        sessionId = 0L,
                        dateEpochDay = d.dateEpochDay,
                        content = d.content,
                        tagsBitmask = d.tagsBitmask,
                        createdAtMs = d.createdAtMs
                    )
                },
                noteNames = dto.noteNames
            )
        }
        val notes = payload.sleepNotes.map { n ->
            SleepNoteEntity(
                name = n.name,
                iconKey = n.iconKey,
                impactType = n.impactType,
                isDefault = n.isDefault,
                displayOrder = n.displayOrder
            )
        }
        val alarms = payload.alarms.map { a ->
            AlarmConfigEntity(
                label = a.label,
                hour = a.hour,
                minute = a.minute,
                daysOfWeekBitmask = a.daysOfWeekBitmask,
                isEnabled = a.isEnabled,
                smartWindowMinutes = a.smartWindowMinutes,
                debtAwareOverride = a.debtAwareOverride,
                ringtoneUri = a.ringtoneUri,
                gentleFadeSeconds = a.gentleFadeSeconds,
                snoozeGestureEnabled = a.snoozeGestureEnabled,
                vibrateEnabled = a.vibrateEnabled
            )
        }
        payload.preferences?.let { p ->
            prefsWriter(
                UserPreferencesState(
                    weekdayWakeHour = p.weekdayWakeHour,
                    weekdayWakeMinute = p.weekdayWakeMinute,
                    weekendScheduleEnabled = p.weekendScheduleEnabled,
                    restDaysBitmask = p.restDaysBitmask,
                    weekendWakeHour = p.weekendWakeHour,
                    weekendWakeMinute = p.weekendWakeMinute,
                    customBedtimeEnabled = p.customBedtimeEnabled,
                    customBedtimeHour = p.customBedtimeHour,
                    customBedtimeMinute = p.customBedtimeMinute,
                    defaultUseAlarm = p.defaultUseAlarm,
                    smartWakeEnabled = p.smartWakeEnabled,
                    optionalCheckInEnabled = p.optionalCheckInEnabled,
                    defaultLatencyFallbackMin = p.defaultLatencyFallbackMin,
                    fontKey = p.fontKey,
                    soundClassificationEnabled = p.soundClassificationEnabled,
                    soundRetentionDays = p.soundRetentionDays,
                    bedtimeReminderEnabled = p.bedtimeReminderEnabled,
                    powerNapDurationMinutes = p.powerNapDurationMinutes,
                    chronotypeMode = p.chronotypeMode,
                    chronotypeQuizScore = p.chronotypeQuizScore,
                    anchorSleepEnabled = p.anchorSleepEnabled,
                    anchorStartHour = p.anchorStartHour,
                    anchorStartMinute = p.anchorStartMinute,
                    caffeineReminderEnabled = p.caffeineReminderEnabled,
                    caffeineCutoffHoursBeforeBed = p.caffeineCutoffHoursBeforeBed,
                    windDownLeadMinutes = p.windDownLeadMinutes,
                    workNightEnabled = p.workNightEnabled,
                    workNightEndHour = p.workNightEndHour,
                    workNightEndMinute = p.workNightEndMinute
                )
            )
        }
        return sleepRecordRepository.importBackupSnapshot(profileData, bundles, notes, alarms)
    }

    private fun encryptPayload(plainJson: String, passphrase: String): EncryptedBackupEnvelope {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = deriveAesKey(passphrase, salt, EncryptedBackupEnvelope.PBKDF2_ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
        return EncryptedBackupEnvelope(
            saltBase64 = Base64.getEncoder().encodeToString(salt),
            ivBase64 = Base64.getEncoder().encodeToString(iv),
            cipherBase64 = Base64.getEncoder().encodeToString(cipherBytes)
        )
    }

    private fun decryptPayload(envelope: EncryptedBackupEnvelope, passphrase: String): String {
        return try {
            val salt = Base64.getDecoder().decode(envelope.saltBase64)
            val iv = Base64.getDecoder().decode(envelope.ivBase64)
            val cipherBytes = Base64.getDecoder().decode(envelope.cipherBase64)
            val key = deriveAesKey(passphrase, salt, envelope.iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Throwable) {
            error("Mật khẩu không đúng hoặc tệp sao lưu bị hỏng.")
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val bytes = factory.generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}