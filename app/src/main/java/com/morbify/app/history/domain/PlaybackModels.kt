package com.morbify.app.history.domain

data class TrackDescriptor(
    val trackName: String?,
    val artistName: String?,
    val albumName: String?,
    val albumArtistName: String?,
    val mediaId: String?,
    val durationMs: Long?,
) {
    val isUsable: Boolean
        get() = (!trackName.isNullOrBlank() || !mediaId.isNullOrBlank()) && !isExplicitlyExcluded

    val isExplicitlyExcluded: Boolean
        get() {
            val normalized = mediaId?.trim()?.lowercase() ?: return false
            if (!normalized.startsWith("spotify:")) return false
            val type = normalized.substringAfter("spotify:").substringBefore(':')
            return type in NON_MUSIC_SPOTIFY_TYPES
        }

    val spotifyTrackUri: String?
        get() = mediaId?.trim()?.takeIf {
            it.startsWith("spotify:track:", ignoreCase = true) ||
                it.startsWith("spotify:local:", ignoreCase = true)
        }

    val isLocalFile: Boolean?
        get() = when {
            mediaId?.startsWith("spotify:local:", ignoreCase = true) == true -> true
            mediaId?.startsWith("spotify:track:", ignoreCase = true) == true -> false
            else -> null
        }

    fun sameIdentityAs(other: TrackDescriptor): Boolean {
        val thisId = mediaId?.trim()?.takeIf { it.isNotEmpty() }
        val otherId = other.mediaId?.trim()?.takeIf { it.isNotEmpty() }
        if (thisId != null && otherId != null) return thisId == otherId
        return normalized(trackName) == normalized(other.trackName) &&
            normalized(artistName) == normalized(other.artistName) &&
            normalized(albumName) == normalized(other.albumName)
    }

    fun merge(other: TrackDescriptor): TrackDescriptor = TrackDescriptor(
        trackName = other.trackName ?: trackName,
        artistName = other.artistName ?: artistName,
        albumName = other.albumName ?: albumName,
        albumArtistName = other.albumArtistName ?: albumArtistName,
        mediaId = other.mediaId ?: mediaId,
        durationMs = other.durationMs?.takeIf { it > 0 } ?: durationMs,
    )

    private fun normalized(value: String?): String? = value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private companion object {
        val NON_MUSIC_SPOTIFY_TYPES = setOf(
            "ad",
            "advertisement",
            "audiobook",
            "chapter",
            "episode",
            "podcast",
            "show",
        )
    }
}

enum class ObservedPlaybackState {
    PLAYING,
    PAUSED,
    BUFFERING,
    STOPPED,
    NONE,
    OTHER,
}

data class PlaybackObservation(
    val wallClockMs: Long,
    val elapsedRealtimeMs: Long,
    val stateUpdatedElapsedMs: Long?,
    val track: TrackDescriptor,
    val state: ObservedPlaybackState,
    val positionMs: Long?,
    val speed: Float,
    val queueId: Long?,
    val playbackType: String?,
    val airplaneMode: Boolean,
)

data class PlaybackRecord(
    val recordId: String,
    val startedAtUtcMs: Long,
    val endedAtUtcMs: Long?,
    val lastObservedAtUtcMs: Long,
    val trackName: String?,
    val artistName: String?,
    val albumName: String?,
    val albumArtistName: String?,
    val spotifyTrackUri: String?,
    val durationMs: Long?,
    val msPlayed: Long,
    val pauseCount: Int,
    val pausedMs: Long,
    val seekCount: Int,
    val startPositionMs: Long?,
    val endPositionMs: Long?,
    val isLocalFile: Boolean?,
    val playbackType: String?,
    val airplaneModeAtStart: Boolean,
    val recordingStatus: String,
    val boundaryReason: String?,
    val syncState: String = SyncState.UNSYNCED,
)

object RecordingStatus {
    const val IN_PROGRESS = "in_progress"
    const val COMPLETE = "complete"
    const val PARTIAL = "partial"
}

object SyncState {
    const val UNSYNCED = "unsynced"
    const val SYNCED = "synced"
    const val CONFLICT = "conflict"
}

object BoundaryReason {
    const val TRACK_CHANGE = "track_change"
    const val POSITION_WRAP_CANDIDATE = "position_wrap_candidate"
    const val PLAYBACK_STOPPED = "playback_stopped"
    const val SESSION_INTERRUPTED = "session_interrupted"
    const val SERVICE_DISCONNECTED = "service_disconnected"
    const val PROCESS_INTERRUPTED = "process_interrupted"
    const val NON_MUSIC_CONTENT = "non_music_content"
}

data class EngineOutput(val recordsToUpsert: List<PlaybackRecord> = emptyList())
