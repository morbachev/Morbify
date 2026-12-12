package com.morbify.app.history.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHistoryEngineTest {
    private var nextId = 0

    @Test
    fun `starts only after playing is observed and does not infer past listening`() {
        val engine = engine()

        assertTrue(engine.onObservation(observation(state = ObservedPlaybackState.BUFFERING)).recordsToUpsert.isEmpty())
        val started = engine.onObservation(observation(elapsed = 5_000, wall = 5_000, position = 80_000))

        assertEquals(1, started.recordsToUpsert.size)
        assertEquals(0, started.recordsToUpsert.single().msPlayed)
        assertEquals(80_000L, started.recordsToUpsert.single().startPositionMs)

        val finalized = engine.onObservation(
            observation(
                elapsed = 10_000,
                wall = 10_000,
                position = 0,
                track = track(id = "spotify:track:b", title = "B"),
            ),
        ).recordsToUpsert.first()
        assertEquals(RecordingStatus.PARTIAL, finalized.recordingStatus)
    }

    @Test
    fun `track change finalizes previous record and starts new playing record`() {
        val engine = engine()
        engine.onObservation(observation())
        engine.onObservation(observation(elapsed = 10_000, wall = 10_000, position = 10_000))

        val output = engine.onObservation(
            observation(
                elapsed = 15_000,
                wall = 15_000,
                position = 0,
                track = track(id = "spotify:track:b", title = "B"),
            ),
        )

        assertEquals(2, output.recordsToUpsert.size)
        assertEquals(RecordingStatus.COMPLETE, output.recordsToUpsert[0].recordingStatus)
        assertEquals(BoundaryReason.TRACK_CHANGE, output.recordsToUpsert[0].boundaryReason)
        assertEquals(15_000, output.recordsToUpsert[0].msPlayed)
        assertEquals(RecordingStatus.IN_PROGRESS, output.recordsToUpsert[1].recordingStatus)
        assertEquals("B", output.recordsToUpsert[1].trackName)
    }

    @Test
    fun `pause time is excluded and counted separately`() {
        val engine = engine()
        engine.onObservation(observation())
        engine.onObservation(
            observation(elapsed = 10_000, wall = 10_000, position = 10_000, state = ObservedPlaybackState.PAUSED),
        )
        engine.onObservation(
            observation(elapsed = 30_000, wall = 30_000, position = 10_000, state = ObservedPlaybackState.PLAYING),
        )
        val result = engine.onObservation(
            observation(
                elapsed = 40_000,
                wall = 40_000,
                position = 20_000,
                track = track(id = "spotify:track:b", title = "B"),
            ),
        ).recordsToUpsert.first()

        assertEquals(20_000, result.msPlayed)
        assertEquals(20_000, result.pausedMs)
        assertEquals(1, result.pauseCount)
    }

    @Test
    fun `forward and backward seeks do not add position jumps to played time`() {
        val engine = engine()
        engine.onObservation(observation())
        engine.onObservation(observation(elapsed = 10_000, wall = 10_000, position = 64_000))
        engine.onObservation(observation(elapsed = 20_000, wall = 20_000, position = 4_000))
        val active = engine.activeRecord()!!

        assertEquals(20_000, active.msPlayed)
        assertEquals(2, active.seekCount)
    }

    @Test
    fun `buffering interval is excluded`() {
        val engine = engine()
        engine.onObservation(observation())
        engine.onObservation(
            observation(elapsed = 10_000, wall = 10_000, position = 10_000, state = ObservedPlaybackState.BUFFERING),
        )
        engine.onObservation(observation(elapsed = 20_000, wall = 20_000, position = 10_000))
        engine.onObservation(observation(elapsed = 30_000, wall = 30_000, position = 20_000))

        assertEquals(20_000, engine.activeRecord()!!.msPlayed)
    }

    @Test
    fun `duplicate event storm does not force database writes`() {
        val engine = engine()
        engine.onObservation(observation())

        val first = engine.onObservation(observation(elapsed = 10, wall = 10, position = 10))
        val second = engine.onObservation(observation(elapsed = 20, wall = 20, position = 20))

        assertTrue(first.recordsToUpsert.isEmpty())
        assertTrue(second.recordsToUpsert.isEmpty())
        assertEquals(20, engine.activeRecord()!!.msPlayed)
    }

    @Test
    fun `same track near-end to start is split as unasserted wrap candidate`() {
        val engine = engine()
        engine.onObservation(observation(position = 241_000, track = track(duration = 244_000)))

        val output = engine.onObservation(
            observation(elapsed = 3_000, wall = 3_000, position = 200, track = track(duration = 244_000)),
        )

        assertEquals(2, output.recordsToUpsert.size)
        assertEquals(BoundaryReason.POSITION_WRAP_CANDIDATE, output.recordsToUpsert[0].boundaryReason)
        assertEquals("spotify:track:a", output.recordsToUpsert[0].spotifyTrackUri)
        assertEquals(200L, output.recordsToUpsert[1].startPositionMs)
    }

    @Test
    fun `service interruption creates partial record without invented end time`() {
        val engine = engine()
        engine.onObservation(observation())

        val partial = engine.onInterruption(
            wallClockMs = 12_000,
            elapsedRealtimeMs = 12_000,
            reason = BoundaryReason.SERVICE_DISCONNECTED,
        ).recordsToUpsert.single()

        assertEquals(RecordingStatus.PARTIAL, partial.recordingStatus)
        assertNull(partial.endedAtUtcMs)
        assertEquals(12_000, partial.msPlayed)
        assertEquals(BoundaryReason.SERVICE_DISCONNECTED, partial.boundaryReason)
    }

    @Test
    fun `local Spotify identifier is retained and identified without album`() {
        val descriptor = track(
            id = "spotify:local:Artist::Title:188",
            title = "Title",
            album = null,
        )

        assertTrue(descriptor.isLocalFile == true)
        assertEquals("spotify:local:Artist::Title:188", descriptor.spotifyTrackUri)
        assertNull(descriptor.albumName)
    }

    @Test
    fun `queue id changes do not create a track boundary`() {
        val engine = engine()
        engine.onObservation(observation(queueId = 7))
        val output = engine.onObservation(observation(elapsed = 20, wall = 20, position = 20, queueId = 8))

        assertEquals(1, output.recordsToUpsert.size)
        assertEquals(RecordingStatus.IN_PROGRESS, output.recordsToUpsert.single().recordingStatus)
        assertFalse(output.recordsToUpsert.single().boundaryReason == BoundaryReason.TRACK_CHANGE)
    }

    @Test
    fun `delayed state callback accrues only to the reported transition time`() {
        val engine = engine()
        engine.onObservation(observation())

        engine.onObservation(
            observation(
                elapsed = 15_000,
                wall = 15_000,
                stateUpdatedElapsed = 10_000,
                position = 10_000,
                state = ObservedPlaybackState.PAUSED,
            ),
        )

        assertEquals(10_000, engine.activeRecord()!!.msPlayed)
        assertEquals(1, engine.activeRecord()!!.pauseCount)
    }

    @Test
    fun `duration enrichment does not split a local track`() {
        val engine = engine()
        val initial = track(
            id = "spotify:local:Artist::Title:188",
            title = "Title",
            album = null,
            duration = 188_000,
        )
        engine.onObservation(observation(track = initial))

        val output = engine.onObservation(
            observation(
                elapsed = 20,
                wall = 20,
                position = 20,
                track = initial.copy(durationMs = 188_499),
            ),
        )

        assertEquals(1, output.recordsToUpsert.size)
        assertEquals(RecordingStatus.IN_PROGRESS, output.recordsToUpsert.single().recordingStatus)
        assertEquals(188_499L, output.recordsToUpsert.single().durationMs)
    }

    @Test
    fun `identified podcast content is not collected and closes an active song`() {
        val engine = engine()
        val episode = track(id = "spotify:episode:podcast", title = "Episode")

        assertTrue(engine.onObservation(observation(track = episode)).recordsToUpsert.isEmpty())

        engine.onObservation(observation(track = track()))
        val output = engine.onObservation(
            observation(elapsed = 10_000, wall = 10_000, track = episode),
        )

        assertEquals(1, output.recordsToUpsert.size)
        assertEquals(BoundaryReason.NON_MUSIC_CONTENT, output.recordsToUpsert.single().boundaryReason)
        assertNull(engine.activeRecord())
    }

    @Test
    fun `song without uri remains collectable including remote playback`() {
        val engine = engine()
        val noUri = track(id = "", title = "Ordinary song").copy(mediaId = null)

        engine.onObservation(observation(track = noUri, playbackType = "remote"))

        assertEquals("Ordinary song", engine.activeRecord()?.trackName)
        assertEquals("remote", engine.activeRecord()?.playbackType)
    }

    @Test
    fun `stale duplicate position sample is not counted as a seek`() {
        val engine = engine()
        engine.onObservation(observation())

        engine.onObservation(
            observation(
                elapsed = 60_000,
                wall = 60_000,
                position = 0,
                stateUpdatedElapsed = 0,
            ),
        )
        engine.onObservation(
            observation(
                elapsed = 61_000,
                wall = 61_000,
                position = 60_000,
                stateUpdatedElapsed = 60_000,
            ),
        )

        assertEquals(0, engine.activeRecord()?.seekCount)
    }

    @Test
    fun `repeat candidate is detected when final five seconds were not observed`() {
        val engine = engine()
        engine.onObservation(observation(position = 180_000, track = track(duration = 244_000)))

        val output = engine.onObservation(
            observation(
                elapsed = 70_000,
                wall = 70_000,
                position = 100,
                stateUpdatedElapsed = 70_000,
                track = track(duration = 244_000),
            ),
        )

        assertEquals(2, output.recordsToUpsert.size)
        assertEquals(BoundaryReason.POSITION_WRAP_CANDIDATE, output.recordsToUpsert.first().boundaryReason)
    }

    @Test
    fun `long unobserved interruption time is capped instead of fully accrued`() {
        val engine = engine()
        engine.onObservation(observation())

        val partial = engine.onInterruption(
            wallClockMs = 3_600_000,
            elapsedRealtimeMs = 3_600_000,
            reason = BoundaryReason.SERVICE_DISCONNECTED,
        ).recordsToUpsert.single()

        assertEquals(75_000, partial.msPlayed)
        assertEquals(RecordingStatus.PARTIAL, partial.recordingStatus)
    }

    @Test
    fun `track change receipt time is used when new track carries stale state timestamp`() {
        val engine = engine()
        engine.onObservation(observation())
        engine.onObservation(observation(elapsed = 60_000, wall = 60_000, position = 60_000))
        engine.onObservation(observation(elapsed = 120_000, wall = 120_000, position = 120_000))

        val completed = engine.onObservation(
            observation(
                elapsed = 180_000,
                wall = 180_000,
                stateUpdatedElapsed = 120_000,
                position = 0,
                track = track(id = "spotify:track:b", title = "B"),
            ),
        ).recordsToUpsert.first()

        assertEquals(180_000L, completed.msPlayed)
        assertEquals(RecordingStatus.COMPLETE, completed.recordingStatus)
        assertEquals(BoundaryReason.TRACK_CHANGE, completed.boundaryReason)
    }

    @Test
    fun `older state sample cannot reopen the previous track`() {
        val engine = engine()
        engine.onObservation(observation(elapsed = 1_000, wall = 1_000, stateUpdatedElapsed = 1_000))
        engine.onObservation(
            observation(
                elapsed = 10_000,
                wall = 10_000,
                stateUpdatedElapsed = 10_000,
                position = 9_000,
                track = track(id = "spotify:track:b", title = "B"),
            ),
        )

        val stale = engine.onObservation(
            observation(
                elapsed = 11_000,
                wall = 11_000,
                stateUpdatedElapsed = 9_000,
                position = 1_000,
                track = track(id = "spotify:track:a", title = "A"),
            ),
        )

        assertTrue(stale.recordsToUpsert.isEmpty())
        assertEquals("B", engine.activeRecord()?.trackName)
    }

    @Test
    fun `position corroborates a long playing interval instead of applying the gap cap`() {
        val engine = engine()
        engine.onObservation(observation(position = 0))
        engine.onObservation(
            observation(
                elapsed = 180_000,
                wall = 180_000,
                stateUpdatedElapsed = 180_000,
                position = 180_000,
            ),
        )

        assertEquals(180_000L, engine.activeRecord()?.msPlayed)
        assertEquals(RecordingStatus.IN_PROGRESS, engine.activeRecord()?.recordingStatus)
    }

    @Test
    fun `new track position beyond its duration is not copied into the new record`() {
        val engine = engine()
        engine.onObservation(observation(position = 1_000))

        val output = engine.onObservation(
            observation(
                elapsed = 10_000,
                wall = 10_000,
                stateUpdatedElapsed = 10_000,
                position = 150_000,
                track = track(id = "spotify:track:b", title = "B", duration = 100_000),
            ),
        )

        assertEquals(2, output.recordsToUpsert.size)
        assertNull(output.recordsToUpsert[1].startPositionMs)
        assertNull(output.recordsToUpsert[1].endPositionMs)
    }

    @Test
    fun `wrap after an untrusted playing gap is retained as partial candidate`() {
        val engine = engine()
        engine.onObservation(observation(position = 241_000, track = track(duration = 244_000)))

        val completed = engine.onObservation(
            observation(
                elapsed = 180_000,
                wall = 180_000,
                position = 100,
                stateUpdatedElapsed = 180_000,
                track = track(duration = 244_000),
            ),
        ).recordsToUpsert.first()

        assertEquals(75_000L, completed.msPlayed)
        assertEquals(RecordingStatus.PARTIAL, completed.recordingStatus)
        assertEquals(BoundaryReason.POSITION_WRAP_CANDIDATE, completed.boundaryReason)
    }

    @Test
    fun `long observed pause does not make an otherwise trusted record partial`() {
        val engine = engine()
        engine.onObservation(observation())
        engine.onObservation(
            observation(
                elapsed = 60_000,
                wall = 60_000,
                position = 60_000,
                state = ObservedPlaybackState.PAUSED,
            ),
        )
        engine.onObservation(
            observation(
                elapsed = 600_000,
                wall = 600_000,
                position = 60_000,
                state = ObservedPlaybackState.PLAYING,
            ),
        )
        val completed = engine.onObservation(
            observation(
                elapsed = 660_000,
                wall = 660_000,
                position = 0,
                track = track(id = "spotify:track:b", title = "B"),
            ),
        ).recordsToUpsert.first()

        assertEquals(120_000L, completed.msPlayed)
        assertEquals(540_000L, completed.pausedMs)
        assertEquals(RecordingStatus.COMPLETE, completed.recordingStatus)
    }

    private fun engine() = PlaybackHistoryEngine(idFactory = { "record-${++nextId}" })

    private fun track(
        id: String = "spotify:track:a",
        title: String = "A",
        album: String? = "Album",
        duration: Long = 244_000,
    ) = TrackDescriptor(
        trackName = title,
        artistName = "Artist",
        albumName = album,
        albumArtistName = "Album Artist",
        mediaId = id,
        durationMs = duration,
    )

    private fun observation(
        elapsed: Long = 0,
        wall: Long = elapsed,
        position: Long = 0,
        state: ObservedPlaybackState = ObservedPlaybackState.PLAYING,
        track: TrackDescriptor = track(),
        queueId: Long = 1,
        stateUpdatedElapsed: Long = elapsed,
        playbackType: String = "local",
    ) = PlaybackObservation(
        wallClockMs = wall,
        elapsedRealtimeMs = elapsed,
        stateUpdatedElapsedMs = stateUpdatedElapsed,
        track = track,
        state = state,
        positionMs = position,
        speed = 1f,
        queueId = queueId,
        playbackType = playbackType,
        airplaneMode = false,
    )
}
