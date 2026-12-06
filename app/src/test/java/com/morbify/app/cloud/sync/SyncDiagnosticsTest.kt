package com.morbify.app.cloud.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDiagnosticsTest {
    @Test
    fun diagnosticKeepsOnlySafeCodesHostAndFieldNames() {
        val safe = SafeSyncDiagnostic(
            occurredAtUtcMs = 1L,
            operation = SyncOperation.MANUAL,
            outcome = SyncOutcome.RETRY,
            stage = "completion",
            code = "upload_content_mismatch",
            transferHost = "SN3302.UP.1DRV.COM",
            conflictFieldNames = listOf("ms_played", "secret value=do-not-copy"),
        ).sanitized()

        assertEquals("sn3302.up.1drv.com", safe.transferHost)
        assertEquals(listOf("ms_played", "custom_field"), safe.conflictFieldNames)
    }

    @Test
    fun unsafeHostIsRemovedAndReportContainsNoRecordContent() {
        val diagnostic = SafeSyncDiagnostic(
            occurredAtUtcMs = 1L,
            operation = SyncOperation.MANUAL,
            outcome = SyncOutcome.PERMANENT_FAILURE,
            stage = "download",
            code = "transfer_origin_rejected",
            transferHost = "user@example.com/path?token=privatevalue",
            conflictFieldNames = listOf("master_metadata_track_name"),
        ).sanitized()
        val report = buildSafeSyncReport(diagnostic)

        assertNull(diagnostic.transferHost)
        assertFalse(report.contains("example.com"))
        assertFalse(report.contains("privatevalue"))
        assertTrue(report.contains("transfer_origin_rejected"))
        assertTrue(report.contains("master_metadata_track_name"))
    }
}
