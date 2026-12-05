package com.morbify.app.history.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PlaybackRecordEntity::class, SyncMetadataEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class MorbifyDatabase : RoomDatabase() {
    abstract fun playbackHistoryDao(): PlaybackHistoryDao
    abstract fun syncMetadataDao(): SyncMetadataDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sync_metadata (
                        id INTEGER NOT NULL PRIMARY KEY,
                        last_attempt_at_utc_ms INTEGER,
                        last_success_at_utc_ms INTEGER,
                        last_restore_at_utc_ms INTEGER,
                        last_error_code TEXT,
                        last_error_message TEXT,
                        retry_not_before_utc_ms INTEGER
                    )
                    """.trimIndent(),
                )
            }
        }
    }
}
