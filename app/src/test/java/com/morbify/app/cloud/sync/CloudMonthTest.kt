package com.morbify.app.cloud.sync

import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class CloudMonthTest {
    @Test
    fun `month partition uses Asia Tokyo rather than UTC`() {
        val record = minimalRecord(Instant.parse("2026-01-31T15:00:00Z").toEpochMilli())

        assertEquals(CloudMonth(2026, 2), CloudMonth.from(record))
    }

    @Test
    fun `month file parser rejects cross-year names and invalid months`() {
        assertEquals(CloudMonth(2026, 12), CloudMonth.parse("2026", "2026-12.json"))
        assertNull(CloudMonth.parse("2025", "2026-12.json"))
        assertNull(CloudMonth.parse("2026", "2026-13.json"))
        assertNull(CloudMonth.parse("misc", "2026-12.json"))
    }

    private fun minimalRecord(effectiveAt: Long) = PlaybackRecordEntity(
        recordId = "33333333-3333-4333-8333-333333333333",
        startedAtUtcMs = effectiveAt - 1_000L,
        endedAtUtcMs = effectiveAt,
        lastObservedAtUtcMs = effectiveAt,
        trackName = null,
        artistName = null,
        albumName = null,
        albumArtistName = null,
        spotifyTrackUri = null,
        durationMs = null,
        msPlayed = 1_000L,
        pauseCount = 0,
        pausedMs = 0L,
        seekCount = 0,
        startPositionMs = null,
        endPositionMs = null,
        isLocalFile = null,
        playbackType = null,
        airplaneModeAtStart = false,
        recordingStatus = RecordingStatus.PARTIAL,
        boundaryReason = null,
        syncState = SyncState.UNSYNCED,
    )
}
