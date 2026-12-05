package com.morbify.app.history.export

import com.morbify.app.diagnostics.DiagnosticJson
import com.morbify.app.diagnostics.SafeText
import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

fun PlaybackRecordEntity.toMorbifyJsonMap(): Map<String, Any?> {
    val base = linkedMapOf<String, Any?>(
        "ts" to endedAtUtcMs?.let { Instant.ofEpochMilli(it).toString() },
        "platform" to "android",
        "ms_played" to msPlayed,
        "conn_country" to null,
        "ip_addr" to null,
        "master_metadata_track_name" to trackName,
        "master_metadata_album_artist_name" to albumArtistName,
        "master_metadata_album_album_name" to albumName,
        "spotify_track_uri" to spotifyTrackUri,
        "episode_name" to null,
        "episode_show_name" to null,
        "spotify_episode_uri" to null,
        "audiobook_title" to null,
        "audiobook_uri" to null,
        "audiobook_chapter_uri" to null,
        "audiobook_chapter_title" to null,
        "reason_start" to null,
        "reason_end" to null,
        "shuffle" to null,
        "skipped" to null,
        "offline" to null,
        "offline_timestamp" to null,
        "incognito_mode" to null,
    )
    base["morbify"] = linkedMapOf(
        "schema_version" to 1,
        "record_id" to recordId,
        "artist_name" to artistName,
        "started_at" to Instant.ofEpochMilli(startedAtUtcMs).toString(),
        "duration_ms" to durationMs,
        "pause_count" to pauseCount,
        "paused_ms" to pausedMs,
        "seek_count" to seekCount,
        "start_position_ms" to startPositionMs,
        "end_position_ms" to endPositionMs,
        "is_local_file" to isLocalFile,
        "playback_type" to playbackType,
        "airplane_mode_at_start" to airplaneModeAtStart,
        "recording_status" to recordingStatus,
        "last_observed_at" to Instant.ofEpochMilli(lastObservedAtUtcMs).toString(),
        "boundary_reason" to boundaryReason,
    )
    return base
}

fun PlaybackRecordEntity.toMorbifyJsonObject(): JSONObject =
    JSONObject(DiagnosticJson.encode(toMorbifyJsonMap()))

object PlaybackRecordJsonParser {
    fun parse(value: JSONObject): PlaybackRecordEntity {
        val extension = value.getJSONObject("morbify")
        require(extension.getInt("schema_version") == 1) { "Unsupported Morbify schema" }
        val recordId = extension.getString("record_id")
        UUID.fromString(recordId)
        val status = extension.getString("recording_status")
        require(status == RecordingStatus.COMPLETE || status == RecordingStatus.PARTIAL) {
            "Cloud record must be finalized"
        }
        val msPlayed = value.getLong("ms_played").nonNegative("ms_played")
        val pauseCount = extension.getInt("pause_count").also { require(it >= 0) }
        val pausedMs = extension.getLong("paused_ms").nonNegative("paused_ms")
        val seekCount = extension.getInt("seek_count").also { require(it >= 0) }
        return PlaybackRecordEntity(
            recordId = recordId,
            startedAtUtcMs = Instant.parse(extension.getString("started_at")).toEpochMilli(),
            endedAtUtcMs = value.nullableString("ts")?.let(Instant::parse)?.toEpochMilli(),
            lastObservedAtUtcMs = Instant.parse(extension.getString("last_observed_at")).toEpochMilli(),
            trackName = SafeText.text(value.nullableString("master_metadata_track_name")),
            artistName = SafeText.text(extension.nullableString("artist_name")),
            albumName = SafeText.text(value.nullableString("master_metadata_album_album_name")),
            albumArtistName = SafeText.text(value.nullableString("master_metadata_album_artist_name")),
            spotifyTrackUri = SafeText.mediaIdentifier(value.nullableString("spotify_track_uri"))
                ?.takeUnless { it.startsWith("[redacted-") },
            durationMs = extension.nullableLong("duration_ms")?.nonNegative("duration_ms"),
            msPlayed = msPlayed,
            pauseCount = pauseCount,
            pausedMs = pausedMs,
            seekCount = seekCount,
            startPositionMs = extension.nullableLong("start_position_ms")?.nonNegative("start_position_ms"),
            endPositionMs = extension.nullableLong("end_position_ms")?.nonNegative("end_position_ms"),
            isLocalFile = extension.nullableBoolean("is_local_file"),
            playbackType = SafeText.text(extension.nullableString("playback_type")),
            airplaneModeAtStart = extension.getBoolean("airplane_mode_at_start"),
            recordingStatus = status,
            boundaryReason = SafeText.text(extension.nullableString("boundary_reason")),
            syncState = SyncState.SYNCED,
        )
    }

    private fun JSONObject.nullableString(name: String): String? =
        if (!has(name) || isNull(name)) null else getString(name)

    private fun JSONObject.nullableLong(name: String): Long? =
        if (!has(name) || isNull(name)) null else getLong(name)

    private fun JSONObject.nullableBoolean(name: String): Boolean? =
        if (!has(name) || isNull(name)) null else getBoolean(name)

    private fun Long.nonNegative(name: String): Long = also { require(it >= 0L) { "$name must be non-negative" } }
}
