package com.morbify.app.history.export

import android.content.Context
import android.database.Cursor
import com.morbify.app.diagnostics.DiagnosticJson
import com.morbify.app.history.data.PlaybackHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

class HistoryJsonExporter(
    context: Context,
    private val repository: PlaybackHistoryRepository,
) {
    private val exportDirectory = File(context.cacheDir, "history-exports")

    suspend fun export(
        format: HistoryExportFormat,
        range: HistoryExportRange = HistoryExportRange.all(),
    ): HistoryExportResult = withContext(Dispatchers.IO) {
        exportDirectory.mkdirs()
        removeExpiredExports()
        val suffix = if (format == HistoryExportFormat.MORBIFY) "" else "_SpotifyCompatible"
        val destination = File(exportDirectory, "${range.fileStem}$suffix.json")
        var count = 0
        repository.exportCursor(range.startInclusiveUtcMs, range.endExclusiveUtcMs).use { cursor ->
            destination.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.append("[\n")
                var first = true
                while (cursor.moveToNext()) {
                    if (!first) writer.append(",\n")
                    writer.append(DiagnosticJson.encode(cursor.toJsonMap(format)))
                    first = false
                    count += 1
                }
                writer.append("\n]\n")
            }
        }
        HistoryExportResult(destination, count)
    }

    private fun Cursor.toJsonMap(format: HistoryExportFormat): Map<String, Any?> {
        val endedAt = nullableLong("ended_at_utc_ms")
        val lastObservedAt = long("last_observed_at_utc_ms")
        val base = linkedMapOf<String, Any?>(
            "ts" to endedAt?.asIsoInstant(),
            "platform" to "android",
            "ms_played" to long("ms_played"),
            "conn_country" to null,
            "ip_addr" to null,
            "master_metadata_track_name" to nullableString("track_name"),
            "master_metadata_album_artist_name" to nullableString("album_artist_name"),
            "master_metadata_album_album_name" to nullableString("album_name"),
            "spotify_track_uri" to nullableString("spotify_track_uri"),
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
        if (format == HistoryExportFormat.MORBIFY) {
            base["morbify"] = linkedMapOf(
                "schema_version" to 1,
                "record_id" to string("record_id"),
                "artist_name" to nullableString("artist_name"),
                "started_at" to long("started_at_utc_ms").asIsoInstant(),
                "duration_ms" to nullableLong("duration_ms"),
                "pause_count" to int("pause_count"),
                "paused_ms" to long("paused_ms"),
                "seek_count" to int("seek_count"),
                "start_position_ms" to nullableLong("start_position_ms"),
                "end_position_ms" to nullableLong("end_position_ms"),
                "is_local_file" to nullableBoolean("is_local_file"),
                "playback_type" to nullableString("playback_type"),
                "airplane_mode_at_start" to boolean("airplane_mode_at_start"),
                "recording_status" to string("recording_status"),
                "last_observed_at" to lastObservedAt.asIsoInstant(),
                "boundary_reason" to nullableString("boundary_reason"),
            )
        }
        return base
    }

    private fun Cursor.index(column: String): Int = getColumnIndexOrThrow(column)
    private fun Cursor.string(column: String): String = getString(index(column))
    private fun Cursor.nullableString(column: String): String? =
        index(column).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.long(column: String): Long = getLong(index(column))
    private fun Cursor.nullableLong(column: String): Long? =
        index(column).let { if (isNull(it)) null else getLong(it) }
    private fun Cursor.int(column: String): Int = getInt(index(column))
    private fun Cursor.boolean(column: String): Boolean = getInt(index(column)) != 0
    private fun Cursor.nullableBoolean(column: String): Boolean? =
        index(column).let { if (isNull(it)) null else getInt(it) != 0 }

    private fun Long.asIsoInstant(): String = Instant.ofEpochMilli(this).toString()

    private fun removeExpiredExports() {
        exportDirectory.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < System.currentTimeMillis() - EXPORT_TTL_MS) {
                file.delete()
            }
        }
    }

    companion object {
        private const val EXPORT_TTL_MS = 24L * 60L * 60L * 1_000L
    }
}

enum class HistoryExportFormat {
    MORBIFY,
    SPOTIFY_COMPATIBLE,
}
