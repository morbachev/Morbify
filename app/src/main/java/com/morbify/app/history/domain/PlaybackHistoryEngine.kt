package com.morbify.app.history.domain

import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

class PlaybackHistoryEngine(
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val checkpointIntervalMs: Long = 60_000L,
    private val seekToleranceMs: Long = 2_000L,
) {
    private var active: ActivePlayback? = null

    fun onObservation(observation: PlaybackObservation): EngineOutput {
        val current = active
        if (current == null) {
            return if (observation.state == ObservedPlaybackState.PLAYING && observation.track.isUsable) {
                val started = start(observation)
                EngineOutput(listOf(started.toRecord()))
            } else {
                EngineOutput()
            }
        }

        if (observation.track.isExplicitlyExcluded) {
            // A non-music metadata change belongs to the newly observed item. Its
            // PlaybackState timestamp can still describe the previous song, so the
            // receipt time is the only reliable cross-track boundary here.
            accrueUntil(current, observation.elapsedRealtimeMs)
            val completed = finish(
                current = current,
                wallClockMs = observation.wallClockMs,
                elapsedRealtimeMs = observation.elapsedRealtimeMs,
                endPositionMs = current.lastPositionMs,
                status = RecordingStatus.COMPLETE,
                boundaryReason = BoundaryReason.NON_MUSIC_CONTENT,
                hasEndTime = true,
            )
            active = null
            return EngineOutput(listOf(completed))
        }

        val effectiveObservation = if (observation.track.isUsable) {
            observation
        } else {
            observation.copy(track = current.track)
        }
        val stateAwareObservation = if (
            effectiveObservation.stateUpdatedElapsedMs != null &&
            effectiveObservation.stateUpdatedElapsedMs < current.lastStateUpdateElapsedMs
        ) {
            effectiveObservation.copy(
                state = current.lastState,
                speed = current.lastSpeed,
            )
        } else {
            effectiveObservation
        }

        if (!current.track.sameIdentityAs(stateAwareObservation.track)) {
            // Do not apply the new track's (or a stale previous track's) position
            // timestamp to the old track. The trusted-gap cap still prevents a long
            // unobserved interval from being invented as playback.
            accrueUntil(current, stateAwareObservation.elapsedRealtimeMs)
            val completed = finish(
                current = current,
                wallClockMs = stateAwareObservation.wallClockMs,
                elapsedRealtimeMs = stateAwareObservation.elapsedRealtimeMs,
                endPositionMs = current.lastPositionMs,
                status = RecordingStatus.COMPLETE,
                boundaryReason = BoundaryReason.TRACK_CHANGE,
                hasEndTime = true,
            )
            active = null
            val records = mutableListOf(completed)
            if (stateAwareObservation.state == ObservedPlaybackState.PLAYING) {
                val started = start(
                    stateAwareObservation.copy(
                        stateUpdatedElapsedMs = stateAwareObservation.elapsedRealtimeMs,
                    ),
                )
                records += started.toRecord()
            }
            return EngineOutput(records)
        }

        if (isPositionWrapCandidate(current, stateAwareObservation)) {
            accrueUntil(current, stateAwareObservation.elapsedRealtimeMs)
            val completed = finish(
                current = current,
                wallClockMs = stateAwareObservation.wallClockMs,
                elapsedRealtimeMs = stateAwareObservation.elapsedRealtimeMs,
                endPositionMs = current.lastPositionMs,
                status = RecordingStatus.COMPLETE,
                boundaryReason = BoundaryReason.POSITION_WRAP_CANDIDATE,
                hasEndTime = true,
            )
            active = null
            val records = mutableListOf(completed)
            if (stateAwareObservation.state == ObservedPlaybackState.PLAYING) {
                val started = start(stateAwareObservation)
                records += started.toRecord()
            }
            return EngineOutput(records)
        }

        val previousState = current.lastState
        val previousTrack = current.track
        val previousQueueId = current.queueId
        val stateChanged = previousState != stateAwareObservation.state
        val mergedTrack = current.track.merge(stateAwareObservation.track)
        val metadataChanged = mergedTrack != previousTrack
        val queueChanged = stateAwareObservation.queueId != null && stateAwareObservation.queueId != previousQueueId
        val seekDetected = isSeek(current, stateAwareObservation)

        accrueUntil(
            current,
            if (stateChanged) transitionElapsed(current, stateAwareObservation) else stateAwareObservation.elapsedRealtimeMs,
        )
        if (stateChanged && stateAwareObservation.state == ObservedPlaybackState.PAUSED) {
            current.pauseCount += 1
        }
        if (seekDetected) current.seekCount += 1

        current.track = mergedTrack
        current.lastWallClockMs = stateAwareObservation.wallClockMs
        current.lastElapsedRealtimeMs = stateAwareObservation.elapsedRealtimeMs
        updatePositionSample(current, stateAwareObservation)
        current.lastState = stateAwareObservation.state
        current.lastSpeed = stateAwareObservation.speed.sanitizedSpeed()
        current.lastStateUpdateElapsedMs = max(
            current.lastStateUpdateElapsedMs,
            stateSampleElapsed(stateAwareObservation),
        )
        current.queueId = stateAwareObservation.queueId ?: current.queueId
        current.playbackType = stateAwareObservation.playbackType ?: current.playbackType

        if (stateAwareObservation.state == ObservedPlaybackState.STOPPED) {
            val completed = finish(
                current = current,
                wallClockMs = stateAwareObservation.wallClockMs,
                elapsedRealtimeMs = stateAwareObservation.elapsedRealtimeMs,
                endPositionMs = current.lastPositionMs,
                status = RecordingStatus.COMPLETE,
                boundaryReason = BoundaryReason.PLAYBACK_STOPPED,
                hasEndTime = true,
            )
            active = null
            return EngineOutput(listOf(completed))
        }

        val checkpointDue = stateAwareObservation.elapsedRealtimeMs - current.lastPersistedElapsedMs >= checkpointIntervalMs
        val shouldPersist = stateChanged || seekDetected || metadataChanged || queueChanged || checkpointDue
        return if (shouldPersist) {
            current.lastPersistedElapsedMs = stateAwareObservation.elapsedRealtimeMs
            EngineOutput(listOf(current.toRecord()))
        } else {
            EngineOutput()
        }
    }

    fun onInterruption(
        wallClockMs: Long,
        elapsedRealtimeMs: Long,
        reason: String,
    ): EngineOutput {
        val current = active ?: return EngineOutput()
        accrueUntil(current, elapsedRealtimeMs)
        val partial = finish(
            current = current,
            wallClockMs = wallClockMs,
            elapsedRealtimeMs = elapsedRealtimeMs,
            endPositionMs = current.lastPositionMs,
            status = RecordingStatus.PARTIAL,
            boundaryReason = reason,
            hasEndTime = false,
        )
        active = null
        return EngineOutput(listOf(partial))
    }

    fun activeRecord(): PlaybackRecord? = active?.toRecord()

    private fun start(observation: PlaybackObservation): ActivePlayback {
        val current = ActivePlayback(
            recordId = idFactory(),
            track = observation.track,
            startedAtUtcMs = observation.wallClockMs,
            lastWallClockMs = observation.wallClockMs,
            lastElapsedRealtimeMs = observation.elapsedRealtimeMs,
            lastPersistedElapsedMs = observation.elapsedRealtimeMs,
            lastState = observation.state,
            lastSpeed = observation.speed.sanitizedSpeed(),
            lastStateUpdateElapsedMs = stateSampleElapsed(observation),
            startPositionMs = observation.positionMs,
            lastPositionMs = observation.positionMs,
            lastPositionSampleElapsedMs = positionSampleElapsed(observation),
            queueId = observation.queueId,
            playbackType = observation.playbackType,
            airplaneModeAtStart = observation.airplaneMode,
            startedMidTrack = (observation.positionMs ?: 0L) > MID_TRACK_POSITION_THRESHOLD_MS,
        )
        active = current
        return current
    }

    private fun accrueUntil(current: ActivePlayback, elapsedRealtimeMs: Long) {
        val intervalMs = (elapsedRealtimeMs - current.lastElapsedRealtimeMs).coerceAtLeast(0L)
        when (current.lastState) {
            ObservedPlaybackState.PLAYING -> {
                val trustedIntervalMs = intervalMs.coerceAtMost(maxTrustedPlayingGapMs)
                current.msPlayed += (trustedIntervalMs * current.lastSpeed).toLong().coerceAtLeast(0L)
                if (intervalMs > maxTrustedPlayingGapMs) current.hadUntrustedObservationGap = true
            }
            ObservedPlaybackState.PAUSED -> current.pausedMs += intervalMs
            else -> Unit
        }
    }

    private fun transitionElapsed(
        current: ActivePlayback,
        observation: PlaybackObservation,
    ): Long {
        val reported = observation.stateUpdatedElapsedMs ?: return observation.elapsedRealtimeMs
        return reported.coerceIn(current.lastElapsedRealtimeMs, observation.elapsedRealtimeMs)
    }

    private fun isSeek(current: ActivePlayback, observation: PlaybackObservation): Boolean {
        val previousPosition = current.lastPositionMs ?: return false
        val currentPosition = observation.positionMs ?: return false
        val previousSampleElapsed = current.lastPositionSampleElapsedMs ?: return false
        val currentSampleElapsed = positionSampleElapsed(observation)
        if (currentSampleElapsed <= previousSampleElapsed) return false
        val elapsed = currentSampleElapsed - previousSampleElapsed
        val expectedPosition = previousPosition + if (current.lastState == ObservedPlaybackState.PLAYING) {
            (elapsed * current.lastSpeed).toLong()
        } else {
            0L
        }
        return abs(currentPosition - expectedPosition) > seekToleranceMs
    }

    private fun isPositionWrapCandidate(
        current: ActivePlayback,
        observation: PlaybackObservation,
    ): Boolean {
        val duration = current.track.durationMs ?: observation.track.durationMs ?: return false
        val previousPosition = current.lastPositionMs ?: return false
        val currentPosition = observation.positionMs ?: return false
        val previousSampleElapsed = current.lastPositionSampleElapsedMs ?: return false
        val currentSampleElapsed = positionSampleElapsed(observation)
        if (currentSampleElapsed <= previousSampleElapsed) return false
        if (duration < 30_000L) return false
        val nearEndThreshold = max((duration * 0.97).toLong(), duration - 5_000L)
        val projectedPreviousPosition = previousPosition + if (current.lastState == ObservedPlaybackState.PLAYING) {
            ((currentSampleElapsed - previousSampleElapsed) * current.lastSpeed).toLong()
        } else {
            0L
        }
        return max(previousPosition, projectedPreviousPosition) >= nearEndThreshold && currentPosition <= 5_000L
    }

    private fun updatePositionSample(current: ActivePlayback, observation: PlaybackObservation) {
        val position = observation.positionMs ?: return
        val sampleElapsed = positionSampleElapsed(observation)
        val previousSampleElapsed = current.lastPositionSampleElapsedMs
        if (previousSampleElapsed == null || sampleElapsed > previousSampleElapsed) {
            current.lastPositionMs = position
            current.lastPositionSampleElapsedMs = sampleElapsed
        }
    }

    private fun positionSampleElapsed(observation: PlaybackObservation): Long =
        observation.stateUpdatedElapsedMs
            ?.coerceIn(0L, observation.elapsedRealtimeMs)
            ?: observation.elapsedRealtimeMs

    private fun stateSampleElapsed(observation: PlaybackObservation): Long =
        observation.stateUpdatedElapsedMs
            ?.coerceIn(0L, observation.elapsedRealtimeMs)
            ?: observation.elapsedRealtimeMs

    private fun finish(
        current: ActivePlayback,
        wallClockMs: Long,
        elapsedRealtimeMs: Long,
        endPositionMs: Long?,
        status: String,
        boundaryReason: String,
        hasEndTime: Boolean,
    ): PlaybackRecord {
        current.lastWallClockMs = wallClockMs
        current.lastElapsedRealtimeMs = elapsedRealtimeMs
        current.lastPositionMs = endPositionMs ?: current.lastPositionMs
        val effectiveStatus = if (
            status == RecordingStatus.COMPLETE &&
                (current.startedMidTrack || current.hadUntrustedObservationGap)
        ) {
            RecordingStatus.PARTIAL
        } else {
            status
        }
        return current.toRecord().copy(
            endedAtUtcMs = wallClockMs.takeIf { hasEndTime },
            recordingStatus = effectiveStatus,
            boundaryReason = boundaryReason,
        )
    }

    private fun Float.sanitizedSpeed(): Float =
        if (isFinite()) coerceIn(0f, 4f) else 0f

    private data class ActivePlayback(
        val recordId: String,
        var track: TrackDescriptor,
        val startedAtUtcMs: Long,
        var lastWallClockMs: Long,
        var lastElapsedRealtimeMs: Long,
        var lastPersistedElapsedMs: Long,
        var lastState: ObservedPlaybackState,
        var lastSpeed: Float,
        var lastStateUpdateElapsedMs: Long,
        var startPositionMs: Long?,
        var lastPositionMs: Long?,
        var lastPositionSampleElapsedMs: Long?,
        var queueId: Long?,
        var playbackType: String?,
        val airplaneModeAtStart: Boolean,
        val startedMidTrack: Boolean,
        var msPlayed: Long = 0L,
        var pauseCount: Int = 0,
        var pausedMs: Long = 0L,
        var seekCount: Int = 0,
        var hadUntrustedObservationGap: Boolean = false,
    ) {
        fun toRecord(): PlaybackRecord = PlaybackRecord(
            recordId = recordId,
            startedAtUtcMs = startedAtUtcMs,
            endedAtUtcMs = null,
            lastObservedAtUtcMs = lastWallClockMs,
            trackName = track.trackName,
            artistName = track.artistName,
            albumName = track.albumName,
            albumArtistName = track.albumArtistName,
            spotifyTrackUri = track.spotifyTrackUri,
            durationMs = track.durationMs,
            msPlayed = msPlayed,
            pauseCount = pauseCount,
            pausedMs = pausedMs,
            seekCount = seekCount,
            startPositionMs = startPositionMs,
            endPositionMs = lastPositionMs,
            isLocalFile = track.isLocalFile,
            playbackType = playbackType,
            airplaneModeAtStart = airplaneModeAtStart,
            recordingStatus = RecordingStatus.IN_PROGRESS,
            boundaryReason = null,
        )
    }

    companion object {
        private const val MID_TRACK_POSITION_THRESHOLD_MS = 2_000L
        private const val OBSERVATION_DELAY_TOLERANCE_MS = 15_000L
    }

    private val maxTrustedPlayingGapMs = checkpointIntervalMs + OBSERVATION_DELAY_TOLERANCE_MS
}
