package com.morbify.app.history.data

import android.database.Cursor
import androidx.room.withTransaction
import com.morbify.app.history.domain.BoundaryReason
import com.morbify.app.history.domain.PlaybackRecord
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState

class PlaybackHistoryRepository(private val database: MorbifyDatabase) {
    private val dao = database.playbackHistoryDao()

    suspend fun persist(records: List<PlaybackRecord>) {
        if (records.isEmpty()) return
        dao.upsertAll(records.map(PlaybackRecord::toEntity))
    }

    suspend fun recoverInterruptedRecords() {
        database.withTransaction {
            val recovered = dao.inProgressRecords().map { entity ->
                entity.copy(
                    endedAtUtcMs = null,
                    recordingStatus = RecordingStatus.PARTIAL,
                    boundaryReason = BoundaryReason.PROCESS_INTERRUPTED,
                )
            }
            if (recovered.isNotEmpty()) dao.upsertAll(recovered)
        }
    }

    suspend fun counts(): HistoryCounts = HistoryCounts(
        finalized = dao.finalizedCount(),
        unsynced = dao.pendingSyncCount(),
        inProgress = dao.inProgressCount(),
    )

    fun exportCursor(startInclusiveUtcMs: Long? = null, endExclusiveUtcMs: Long? = null): Cursor =
        dao.exportCursor(startInclusiveUtcMs, endExclusiveUtcMs)

    suspend fun pendingSyncRecords(): List<PlaybackRecordEntity> = dao.pendingSyncRecords()

    suspend fun allFinalized(): List<PlaybackRecordEntity> = dao.allFinalized()

    suspend fun finalizedInRange(startInclusiveUtcMs: Long, endExclusiveUtcMs: Long): List<PlaybackRecordEntity> =
        dao.finalizedInRange(startInclusiveUtcMs, endExclusiveUtcMs)

    suspend fun recordsByIds(recordIds: Collection<String>): Map<String, PlaybackRecordEntity> =
        recordIds.chunked(SQLITE_BIND_CHUNK)
            .flatMap { dao.recordsByIds(it) }
            .associateBy(PlaybackRecordEntity::recordId)

    suspend fun insertRestored(records: List<PlaybackRecordEntity>): Int {
        var inserted = 0
        records.chunked(SQLITE_BIND_CHUNK).forEach { chunk ->
            inserted += dao.insertIgnoringExisting(chunk).count { it != -1L }
        }
        return inserted
    }

    suspend fun updateSyncState(recordIds: Collection<String>, syncState: String) {
        recordIds.chunked(SQLITE_BIND_CHUNK).forEach { dao.updateSyncState(it, syncState) }
    }

    suspend fun markSynced(recordIds: Collection<String>) = updateSyncState(recordIds, SyncState.SYNCED)

    companion object {
        private const val SQLITE_BIND_CHUNK = 500
    }
}

data class HistoryCounts(
    val finalized: Int,
    val unsynced: Int,
    val inProgress: Int,
)
