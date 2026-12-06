package com.morbify.app.cloud.sync

import com.morbify.app.history.domain.SyncState
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncSummaryCalculatorTest {
    @Test
    fun mixedStatesCountNewConfirmedNewConflictExistingAndResolvedSeparately() {
        val merge = MergeResult(
            json = "[]",
            changed = true,
            addedRecordIds = setOf("new-upload", "already-synced-cloud-repair"),
            matchedRecordIds = setOf("confirmed", "resolved"),
            conflictingRecordIds = setOf("new-conflict", "existing-conflict"),
            conflictFieldNames = setOf("ms_played"),
        )
        val states = mapOf(
            "new-upload" to SyncState.UNSYNCED,
            "already-synced-cloud-repair" to SyncState.SYNCED,
            "confirmed" to SyncState.UNSYNCED,
            "resolved" to SyncState.CONFLICT,
            "new-conflict" to SyncState.UNSYNCED,
            "existing-conflict" to SyncState.CONFLICT,
        )

        val summary = SyncSummaryCalculator.addMonth(SyncSummary(), merge, states, uploaded = true)

        assertEquals(1, summary.uploadedFiles)
        assertEquals(1, summary.newlyUploadedRecords)
        assertEquals(1, summary.confirmedExistingRecords)
        assertEquals(1, summary.newConflicts)
        assertEquals(1, summary.existingConflicts)
        assertEquals(1, summary.resolvedConflicts)
        assertEquals(setOf("ms_played"), summary.conflictFieldNames)
    }

    @Test
    fun existingConflictIsNotCountedAsNewOnLaterRuns() {
        val merge = MergeResult(
            json = "[]",
            changed = false,
            addedRecordIds = emptySet(),
            matchedRecordIds = emptySet(),
            conflictingRecordIds = setOf("conflict"),
            conflictFieldNames = setOf("duration_ms"),
        )

        val summary = SyncSummaryCalculator.addMonth(
            SyncSummary(),
            merge,
            mapOf("conflict" to SyncState.CONFLICT),
            uploaded = false,
        )

        assertEquals(0, summary.newConflicts)
        assertEquals(1, summary.existingConflicts)
    }
}
