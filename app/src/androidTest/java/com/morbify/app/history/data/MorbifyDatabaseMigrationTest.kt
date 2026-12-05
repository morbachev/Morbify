package com.morbify.app.history.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MorbifyDatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        MorbifyDatabase::class.java,
    )

    @Test
    fun migration1To2PreservesPlaybackHistoryAndAddsSyncMetadata() {
        helper.createDatabase(DATABASE_NAME, 1).apply {
            insertPhaseOneRecord()
            close()
        }

        val migrated = helper.runMigrationsAndValidate(
            DATABASE_NAME,
            2,
            true,
            MorbifyDatabase.MIGRATION_1_2,
        )

        migrated.query("SELECT track_name, ms_played FROM playback_records WHERE record_id = ?", arrayOf(ID))
            .use { cursor ->
                cursor.moveToFirst()
                assertEquals("Preserved track", cursor.getString(0))
                assertEquals(12_345L, cursor.getLong(1))
            }
        migrated.query("SELECT COUNT(*) FROM sync_metadata").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }

    private fun SupportSQLiteDatabase.insertPhaseOneRecord() {
        execSQL(
            """
            INSERT INTO playback_records (
                record_id, started_at_utc_ms, ended_at_utc_ms, last_observed_at_utc_ms,
                track_name, artist_name, album_name, album_artist_name, spotify_track_uri,
                duration_ms, ms_played, pause_count, paused_ms, seek_count,
                start_position_ms, end_position_ms, is_local_file, playback_type,
                airplane_mode_at_start, recording_status, boundary_reason, sync_state
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf<Any?>(
                ID, 1_000L, 20_000L, 20_000L,
                "Preserved track", "Artist", "Album", "Artist", "spotify:track:test",
                30_000L, 12_345L, 0, 0L, 0,
                0L, 12_345L, 0, "local_device",
                0, "complete", "track_change", "unsynced",
            ),
        )
    }

    companion object {
        private const val DATABASE_NAME = "phase1-to-phase2-migration"
        private const val ID = "44444444-4444-4444-8444-444444444444"
    }
}
