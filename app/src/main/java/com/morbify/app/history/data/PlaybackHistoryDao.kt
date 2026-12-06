package com.morbify.app.history.data

import android.database.Cursor
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface PlaybackHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<PlaybackRecordEntity>)

    @Query("SELECT * FROM playback_records WHERE recording_status = 'in_progress'")
    suspend fun inProgressRecords(): List<PlaybackRecordEntity>

    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM playback_records WHERE recording_status != 'in_progress' AND sync_state = 'synced') AS synced,
          (SELECT COUNT(*) FROM playback_records WHERE recording_status != 'in_progress' AND sync_state = 'unsynced') AS unsynced,
          (SELECT COUNT(*) FROM playback_records WHERE recording_status != 'in_progress' AND sync_state = 'conflict') AS conflict_count,
          (SELECT COUNT(*) FROM playback_records WHERE recording_status = 'in_progress') AS in_progress
        """,
    )
    suspend fun countSnapshot(): HistoryCountSnapshot

    @Query(
        """
        SELECT * FROM playback_records
        WHERE recording_status != 'in_progress'
          AND (:startInclusiveUtcMs IS NULL OR COALESCE(ended_at_utc_ms, last_observed_at_utc_ms) >= :startInclusiveUtcMs)
          AND (:endExclusiveUtcMs IS NULL OR COALESCE(ended_at_utc_ms, last_observed_at_utc_ms) < :endExclusiveUtcMs)
        ORDER BY COALESCE(ended_at_utc_ms, last_observed_at_utc_ms) ASC, record_id ASC
        """,
    )
    fun exportCursor(startInclusiveUtcMs: Long?, endExclusiveUtcMs: Long?): Cursor

    @Query(
        """
        SELECT * FROM playback_records
        WHERE recording_status != 'in_progress'
          AND COALESCE(ended_at_utc_ms, last_observed_at_utc_ms) >= :startInclusiveUtcMs
          AND COALESCE(ended_at_utc_ms, last_observed_at_utc_ms) < :endExclusiveUtcMs
        ORDER BY COALESCE(ended_at_utc_ms, last_observed_at_utc_ms) ASC, record_id ASC
        """,
    )
    suspend fun finalizedInRange(startInclusiveUtcMs: Long, endExclusiveUtcMs: Long): List<PlaybackRecordEntity>

    @Query("SELECT * FROM playback_records WHERE recording_status != 'in_progress' ORDER BY COALESCE(ended_at_utc_ms, last_observed_at_utc_ms), record_id")
    suspend fun allFinalized(): List<PlaybackRecordEntity>

    @Query("SELECT * FROM playback_records WHERE recording_status != 'in_progress' AND sync_state IN (:syncStates)")
    suspend fun recordsForSyncStates(syncStates: List<String>): List<PlaybackRecordEntity>

    @Query("SELECT * FROM playback_records WHERE record_id IN (:recordIds)")
    suspend fun recordsByIds(recordIds: List<String>): List<PlaybackRecordEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoringExisting(records: List<PlaybackRecordEntity>): List<Long>

    @Query("UPDATE playback_records SET sync_state = :syncState WHERE record_id IN (:recordIds)")
    suspend fun updateSyncState(recordIds: List<String>, syncState: String)
}

data class HistoryCountSnapshot(
    val synced: Int,
    val unsynced: Int,
    @androidx.room.ColumnInfo(name = "conflict_count")
    val conflict: Int,
    @androidx.room.ColumnInfo(name = "in_progress")
    val inProgress: Int,
)
