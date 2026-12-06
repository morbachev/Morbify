package com.morbify.app.history.data

import android.database.Cursor
import androidx.room.withTransaction
import com.morbify.app.history.domain.BoundaryReason
import com.morbify.app.history.domain.PlaybackRecord
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState
import com.morbify.app.history.export.PlaybackRecordJsonParser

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

    suspend fun counts(): HistoryCounts = dao.countSnapshot().let { snapshot ->
        HistoryCounts(
            finalized = snapshot.synced + snapshot.unsynced + snapshot.conflict,
            synced = snapshot.synced,
            unsynced = snapshot.unsynced,
            conflict = snapshot.conflict,
            inProgress = snapshot.inProgress,
        )
    }

    fun exportCursor(startInclusiveUtcMs: Long? = null, endExclusiveUtcMs: Long? = null): Cursor =
        dao.exportCursor(startInclusiveUtcMs, endExclusiveUtcMs)

    suspend fun recordsForSyncStates(syncStates: Collection<String>): List<PlaybackRecordEntity> =
        if (syncStates.isEmpty()) emptyList() else dao.recordsForSyncStates(syncStates.toList())

    suspend fun unsyncedRecords(): List<PlaybackRecordEntity> =
        recordsForSyncStates(listOf(SyncState.UNSYNCED))

    suspend fun conflictRecords(): List<PlaybackRecordEntity> =
        recordsForSyncStates(listOf(SyncState.CONFLICT))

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

    suspend fun markSyncedIfUnchanged(expectedRecords: Collection<PlaybackRecordEntity>): Set<String> =
        database.withTransaction {
            val current = recordsByIds(expectedRecords.map(PlaybackRecordEntity::recordId))
            val eligible = expectedRecords.filter { expected ->
                val actual = current[expected.recordId]
                actual != null &&
                    actual.recordingStatus != RecordingStatus.IN_PROGRESS &&
                    actual.syncState != SyncState.SYNCED &&
                    PlaybackRecordJsonParser.sameRecord(actual, expected)
            }
            if (eligible.isNotEmpty()) {
                dao.updateSyncState(eligible.map(PlaybackRecordEntity::recordId), SyncState.SYNCED)
            }
            eligible.mapTo(linkedSetOf(), PlaybackRecordEntity::recordId)
        }

    companion object {
        private const val SQLITE_BIND_CHUNK = 500
    }
}

data class HistoryCounts(
    val finalized: Int,
    val synced: Int,
    val unsynced: Int,
    val conflict: Int,
    val inProgress: Int,
)
