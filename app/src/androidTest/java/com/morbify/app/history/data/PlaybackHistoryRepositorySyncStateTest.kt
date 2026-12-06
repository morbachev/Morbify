package com.morbify.app.history.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackHistoryRepositorySyncStateTest {
    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        MorbifyDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun closeDatabase() = database.close()

    @Test
    fun matchingUnsyncedAndConflictBecomeSyncedButInProgressDoesNot() = runBlocking {
        val unsynced = record("unsynced", SyncState.UNSYNCED)
        val conflict = record("conflict", SyncState.CONFLICT)
        val inProgress = record("in-progress", SyncState.UNSYNCED, RecordingStatus.IN_PROGRESS)
        database.playbackHistoryDao().upsertAll(listOf(unsynced, conflict, inProgress))

        val changed = PlaybackHistoryRepository(database).markSyncedIfUnchanged(
            listOf(unsynced, conflict, inProgress),
        )

        assertEquals(setOf("unsynced", "conflict"), changed)
        val rows = database.playbackHistoryDao().recordsByIds(listOf("unsynced", "conflict", "in-progress"))
            .associateBy(PlaybackRecordEntity::recordId)
        assertEquals(SyncState.SYNCED, rows.getValue("unsynced").syncState)
        assertEquals(SyncState.SYNCED, rows.getValue("conflict").syncState)
        assertEquals(SyncState.UNSYNCED, rows.getValue("in-progress").syncState)
    }

    private fun record(
        id: String,
        syncState: String,
        recordingStatus: String = RecordingStatus.COMPLETE,
    ) = PlaybackRecordEntity(
        recordId = id,
        startedAtUtcMs = 1_000L,
        endedAtUtcMs = if (recordingStatus == RecordingStatus.IN_PROGRESS) null else 2_000L,
        lastObservedAtUtcMs = 2_000L,
        trackName = "Track",
        artistName = "Artist",
        albumName = "Album",
        albumArtistName = "Artist",
        spotifyTrackUri = "spotify:track:test",
        durationMs = 180_000L,
        msPlayed = 1_000L,
        pauseCount = 0,
        pausedMs = 0L,
        seekCount = 0,
        startPositionMs = 0L,
        endPositionMs = 1_000L,
        isLocalFile = false,
        playbackType = "local_device",
        airplaneModeAtStart = false,
        recordingStatus = recordingStatus,
        boundaryReason = null,
        syncState = syncState,
    )
}
