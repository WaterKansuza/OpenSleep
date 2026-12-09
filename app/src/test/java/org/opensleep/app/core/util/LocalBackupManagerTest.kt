package org.opensleep.app.core.util

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.opensleep.app.data.local.db.NoteImpactType
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.TrackingMode
import org.opensleep.app.data.local.db.WakeMode
import org.opensleep.app.data.local.db.entity.AlarmConfigEntity
import org.opensleep.app.data.local.db.entity.DreamJournalEntity
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.repository.InMemorySleepRecordStore
import org.opensleep.app.data.repository.SleepRecordRepository
import org.opensleep.app.data.repository.UserPreferencesState
import org.opensleep.app.domain.engine.SleepDebtEngine
import java.time.ZoneOffset

class LocalBackupManagerTest {

    @Test
    fun `v4 encrypted backup round-trips sessions, dreams, notes, alarms, and preferences and rejects wrong passphrase`() = runTest {
        val sourceStore = InMemorySleepRecordStore()
        sourceStore.seedNotes(
            listOf(SleepNoteEntity(id = 1L, name = "Late Coffee", iconKey = "coffee", impactType = NoteImpactType.NEGATIVE))
        )
        sourceStore.seedAlarms(
            listOf(AlarmConfigEntity(id = 1L, label = "Work", hour = 8, minute = 30, daysOfWeekBitmask = 0b0011111))
        )
        val sourceRepo = SleepRecordRepository(sourceStore, SleepDebtEngine())
        val sid = sourceRepo.logManualSession(
            epochDay = 20_500L,
            bedHour = 2,
            bedMinute = 0,
            wakeHour = 9,
            wakeMinute = 0,
            wakeMode = WakeMode.SMART_ALARM,
            generateDemoStages = false,
            zoneId = ZoneOffset.UTC
        )!!
        sourceRepo.submitMorningCheckIn(sid, energyScore = 4, selectedNoteIds = setOf(1L), dreamContent = "Neon ocean")

        val sourcePrefs = UserPreferencesState(
            weekdayWakeHour = 8,
            weekdayWakeMinute = 30,
            chronotypeMode = "NIGHT_OWL",
            anchorSleepEnabled = true,
            anchorStartHour = 4
        )
        val sourceBackupMgr = LocalBackupManager(
            context = null,
            sleepRecordRepository = sourceRepo,
            prefsReader = { sourcePrefs },
            prefsWriter = { }
        )

        val snapshot = sourceRepo.readRealBackupSnapshot()
        val payload = sourceBackupMgr.buildBackupPayload(snapshot, sourcePrefs, exportedAtMs = 123_456L)
        val encrypted = sourceBackupMgr.serializePayload(payload, passphrase = "correct-horse-battery")
        assertTrue(encrypted.contains(EncryptedBackupEnvelope.ENCRYPTED_FORMAT_ID))

        val targetStore = InMemorySleepRecordStore()
        val targetRepo = SleepRecordRepository(targetStore, SleepDebtEngine())
        var restoredPrefs: UserPreferencesState? = null
        val targetBackupMgr = LocalBackupManager(
            context = null,
            sleepRecordRepository = targetRepo,
            prefsReader = { UserPreferencesState() },
            prefsWriter = { restoredPrefs = it }
        )

        // Wrong passphrase must fail
        try {
            targetBackupMgr.importSerializedBackup(encrypted, passphrase = "wrong-password")
            fail("Expected decryption error on wrong passphrase")
        } catch (_: IllegalStateException) {
            // expected
        }

        // Correct passphrase imports once and deduplicates on second import
        val importedFirst = targetBackupMgr.importSerializedBackup(encrypted, passphrase = "correct-horse-battery")
        val importedSecond = targetBackupMgr.importSerializedBackup(encrypted, passphrase = "correct-horse-battery")
        assertEquals(1, importedFirst)
        assertEquals(0, importedSecond)

        val restoredSession = targetRepo.getRecentRealSessions(20_499L, 20_501L).single()
        assertEquals("Neon ocean", targetStore.getDreamForSession(restoredSession.id)?.content)
        assertEquals(1, targetStore.getAttachedNoteIds(restoredSession.id).size)
        assertEquals(1, targetStore.getAlarms().size)
        assertEquals("NIGHT_OWL", restoredPrefs?.chronotypeMode)
        assertEquals(true, restoredPrefs?.anchorSleepEnabled)
    }

    @Test
    fun `legacy v3 backup JSON without notes, alarms, or preferences imports cleanly`() = runTest {
        val legacyV3Json = """
            {
              "schemaVersion": 3,
              "exportedAtMs": 1000,
              "ageGroup": "ADULT",
              "targetSleepNeedMinutes": 450,
              "calibratedSleepNeedMinutes": 450,
              "autoCalibrateEnabled": false,
              "typicalWakeMinutesOfDay": 480,
              "sessions": [
                {
                  "referenceDateEpochDay": 20400,
                  "sessionType": "${SessionType.NIGHT.name}",
                  "trackingMode": "${TrackingMode.PASSIVE.name}",
                  "wakeMode": "${WakeMode.NATURAL_NO_ALARM.name}",
                  "startTimeMs": 50000,
                  "endTimeMs": 27050000,
                  "asleepTimeMs": 50000,
                  "wakeUpTimeMs": 27050000,
                  "zoneOffsetSeconds": 0,
                  "awakeDurationMs": 0,
                  "sleepDurationMs": 27000000,
                  "lightSleepMs": 27000000,
                  "deepSleepMs": 0,
                  "remSleepMs": 0,
                  "microAwakeningsCount": 0,
                  "sleepQualityFactor": 1.0
                }
              ]
            }
        """.trimIndent()

        val store = InMemorySleepRecordStore()
        val repo = SleepRecordRepository(store, SleepDebtEngine())
        val mgr = LocalBackupManager(null, repo, { UserPreferencesState() }, { })

        val count = mgr.importPlainJson(legacyV3Json)
        assertEquals(1, count)
        assertEquals(450, repo.getProfile().targetSleepNeedMinutes)
    }
}
