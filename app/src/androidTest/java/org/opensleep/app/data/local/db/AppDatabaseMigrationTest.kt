package org.opensleep.app.data.local.db

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.opensleep.app.core.di.DatabaseModule
import org.opensleep.app.data.local.db.entity.DreamJournalEntity
import org.opensleep.app.data.local.db.entity.SessionNoteCrossRef
import org.opensleep.app.data.local.db.entity.SleepNoteEntity
import org.opensleep.app.data.local.db.entity.SleepSessionEntity

@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun migrate1To3_preservesRowsWithDefaultWakeModeAndIsDemo() {
        helper.createDatabase("test_migration_1_3.db", 1).apply {
            execSQL(
                """
                INSERT INTO sleep_session (
                    id, referenceDateEpochDay, sessionType, trackingMode,
                    startTimeMs, endTimeMs, asleepTimeMs, wakeUpTimeMs,
                    zoneOffsetSeconds, awakeDurationMs, sleepDurationMs,
                    lightSleepMs, deepSleepMs, remSleepMs,
                    microAwakeningsCount, sleepQualityFactor, sleepRating, isIncomplete
                ) VALUES (
                    10, 20000, 'NIGHT', 'PASSIVE',
                    1000, 28801000, 1000, 28801000,
                    0, 0, 28800000,
                    28800000, 0, 0,
                    0, 1.0, 4, 0
                )
                """.trimIndent()
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            "test_migration_1_3.db",
            3,
            true,
            DatabaseModule.MIGRATION_1_2,
            DatabaseModule.MIGRATION_2_3
        )
        migrated.query("SELECT wakeMode, isDemo FROM sleep_session WHERE id = 10").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("NATURAL_NO_ALARM", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
        }
        migrated.close()
    }

    @Test
    fun migrate2To3_preservesRowsWithIsDemoDefaultZero() {
        helper.createDatabase("test_migration_2_3.db", 2).apply {
            execSQL(
                """
                INSERT INTO sleep_session (
                    id, referenceDateEpochDay, sessionType, trackingMode, wakeMode,
                    startTimeMs, endTimeMs, asleepTimeMs, wakeUpTimeMs,
                    zoneOffsetSeconds, awakeDurationMs, sleepDurationMs,
                    lightSleepMs, deepSleepMs, remSleepMs,
                    microAwakeningsCount, sleepQualityFactor, sleepRating, isIncomplete
                ) VALUES (
                    20, 20100, 'NIGHT', 'PASSIVE', 'SMART_ALARM',
                    2000, 28802000, 2000, 28802000,
                    0, 0, 28800000,
                    28800000, 0, 0,
                    0, 1.0, 5, 0
                )
                """.trimIndent()
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            "test_migration_2_3.db",
            3,
            true,
            DatabaseModule.MIGRATION_2_3
        )
        migrated.query("SELECT wakeMode, isDemo FROM sleep_session WHERE id = 20").use { cursor ->
            assertEquals(1, cursor.count)
            cursor.moveToFirst()
            assertEquals("SMART_ALARM", cursor.getString(0))
            assertEquals(0, cursor.getInt(1))
        }
        migrated.close()
    }

    @Test
    fun daoQueries_dreamJournalAndNotesCrossRefWorkInMemory() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.sleepSessionDao()
            val sid = dao.insertSession(
                SleepSessionEntity(
                    referenceDateEpochDay = 20_500L,
                    startTimeMs = 1_000L,
                    endTimeMs = 2_000L,
                    asleepTimeMs = 1_000L,
                    wakeUpTimeMs = 2_000L,
                    zoneOffsetSeconds = 0
                )
            )
            val noteId = dao.insertNote(SleepNoteEntity(name = "Late Coffee", iconKey = "coffee"))
            dao.attachNoteToSession(SessionNoteCrossRef(sid, noteId))
            dao.insertDream(DreamJournalEntity(sessionId = sid, dateEpochDay = 20_500L, content = "Flying", createdAtMs = 5L))

            assertEquals(listOf("Late Coffee"), dao.getNotesForSession(sid).map { it.name })
            assertEquals("Flying", dao.observeAllDreams().first().single().content)
            assertFalse(dao.getSessionById(sid)!!.isDemo)
        } finally {
            db.close()
        }
    }
}
