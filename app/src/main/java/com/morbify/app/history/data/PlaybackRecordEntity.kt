package com.morbify.app.history.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.morbify.app.history.domain.PlaybackRecord

@Entity(
    tableName = "playback_records",
    indices = [
        Index(value = ["recording_status"]),
        Index(value = ["sync_state"]),
        Index(value = ["ended_at_utc_ms"]),
        Index(value = ["last_observed_at_utc_ms"]),
    ],
)
data class PlaybackRecordEntity(
    @PrimaryKey
    @ColumnInfo(name = "record_id")
    val recordId: String,
    @ColumnInfo(name = "started_at_utc_ms")
    val startedAtUtcMs: Long,
    @ColumnInfo(name = "ended_at_utc_ms")
    val endedAtUtcMs: Long?,
    @ColumnInfo(name = "last_observed_at_utc_ms")
    val lastObservedAtUtcMs: Long,
    @ColumnInfo(name = "track_name")
    val trackName: String?,
    @ColumnInfo(name = "artist_name")
    val artistName: String?,
    @ColumnInfo(name = "album_name")
    val albumName: String?,
    @ColumnInfo(name = "album_artist_name")
    val albumArtistName: String?,
    @ColumnInfo(name = "spotify_track_uri")
    val spotifyTrackUri: String?,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long?,
    @ColumnInfo(name = "ms_played")
    val msPlayed: Long,
    @ColumnInfo(name = "pause_count")
    val pauseCount: Int,
    @ColumnInfo(name = "paused_ms")
    val pausedMs: Long,
    @ColumnInfo(name = "seek_count")
    val seekCount: Int,
    @ColumnInfo(name = "start_position_ms")
    val startPositionMs: Long?,
    @ColumnInfo(name = "end_position_ms")
    val endPositionMs: Long?,
    @ColumnInfo(name = "is_local_file")
    val isLocalFile: Boolean?,
    @ColumnInfo(name = "playback_type")
    val playbackType: String?,
    @ColumnInfo(name = "airplane_mode_at_start")
    val airplaneModeAtStart: Boolean,
    @ColumnInfo(name = "recording_status")
    val recordingStatus: String,
    @ColumnInfo(name = "boundary_reason")
    val boundaryReason: String?,
    @ColumnInfo(name = "sync_state")
    val syncState: String,
)

internal fun PlaybackRecord.toEntity() = PlaybackRecordEntity(
    recordId = recordId,
    startedAtUtcMs = startedAtUtcMs,
    endedAtUtcMs = endedAtUtcMs,
    lastObservedAtUtcMs = lastObservedAtUtcMs,
    trackName = trackName,
    artistName = artistName,
    albumName = albumName,
    albumArtistName = albumArtistName,
    spotifyTrackUri = spotifyTrackUri,
    durationMs = durationMs,
    msPlayed = msPlayed,
    pauseCount = pauseCount,
    pausedMs = pausedMs,
    seekCount = seekCount,
    startPositionMs = startPositionMs,
    endPositionMs = endPositionMs,
    isLocalFile = isLocalFile,
    playbackType = playbackType,
    airplaneModeAtStart = airplaneModeAtStart,
    recordingStatus = recordingStatus,
    boundaryReason = boundaryReason,
    syncState = syncState,
)
