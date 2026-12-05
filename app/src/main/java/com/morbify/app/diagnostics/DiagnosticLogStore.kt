package com.morbify.app.diagnostics

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

internal class DiagnosticLogStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val logDirectory = File(context.noBackupFilesDir, "diagnostics").apply { mkdirs() }
    private val logFile = File(logDirectory, "events.ndjson")
    private val exportDirectory = File(context.cacheDir, "diagnostic-exports")
    private var sequence = preferences.getLong(KEY_SEQUENCE, 0L)
    private var eventCount = if (logFile.exists()) logFile.useLines { it.count() } else 0

    val isActive: Boolean
        @Synchronized get() = preferences.getBoolean(KEY_ACTIVE, false)

    val captureId: String?
        @Synchronized get() = preferences.getString(KEY_CAPTURE_ID, null)

    @Synchronized
    fun startCapture(): String {
        val existing = captureId
        if (isActive && existing != null) return existing
        val id = UUID.randomUUID().toString()
        preferences.edit {
            putBoolean(KEY_ACTIVE, true)
            putString(KEY_CAPTURE_ID, id)
        }
        return id
    }

    @Synchronized
    fun stopCapture() {
        preferences.edit { putBoolean(KEY_ACTIVE, false) }
    }

    @Synchronized
    fun append(eventType: String, sessionId: String?, payload: DiagnosticPayload) {
        if (!isActive) return
        val activeCaptureId = captureId ?: return
        sequence += 1
        preferences.edit { putLong(KEY_SEQUENCE, sequence) }

        val values = linkedMapOf<String, Any?>(
            "schema_version" to 1,
            "capture_id" to activeCaptureId,
            "sequence" to sequence,
            "wall_clock_utc" to Instant.now().toString(),
            "elapsed_realtime_ms" to SystemClock.elapsedRealtime(),
            "event_type" to eventType,
            "session_id" to sessionId,
            "source_package" to SPOTIFY_PACKAGE,
            "service_state" to payload.serviceState,
            "track_name" to SafeText.text(payload.trackName),
            "artist_name" to SafeText.text(payload.artistName),
            "album_name" to SafeText.text(payload.albumName),
            "album_artist_name" to SafeText.text(payload.albumArtistName),
            "media_id" to SafeText.mediaIdentifier(payload.mediaId),
            "media_uri" to SafeText.mediaIdentifier(payload.mediaUri),
            "duration_ms" to payload.durationMs,
            "playback_state" to payload.playbackState,
            "position_ms" to payload.positionMs,
            "playback_update_elapsed_ms" to payload.playbackUpdateElapsedMs,
            "speed" to payload.speed,
            "actions" to payload.actions,
            "active_queue_item_id" to payload.activeQueueItemId,
            "playback_type" to payload.playbackType,
            "volume_control" to payload.volumeControl,
            "current_volume" to payload.currentVolume,
            "max_volume" to payload.maxVolume,
            "audio_usage" to payload.audioUsage,
            "audio_content_type" to payload.audioContentType,
            "notification_title" to SafeText.text(payload.notificationTitle),
            "notification_text" to SafeText.text(payload.notificationText),
            "notification_sub_text" to SafeText.text(payload.notificationSubText),
            "notification_removal_reason" to payload.notificationRemovalReason,
            "detail" to SafeText.text(payload.detail),
        )
        logFile.appendText(DiagnosticJson.encode(values) + "\n", Charsets.UTF_8)
        eventCount += 1
        trimIfNeeded()
    }

    @Synchronized
    fun stats(): LogStats {
        if (!logFile.exists()) return LogStats(0, 0)
        return LogStats(eventCount, logFile.length())
    }

    @Synchronized
    fun clear() {
        if (logFile.exists()) logFile.delete()
        sequence = 0
        eventCount = 0
        preferences.edit { putLong(KEY_SEQUENCE, 0L) }
    }

    @Synchronized
    fun createJsonExport(): File {
        exportDirectory.mkdirs()
        exportDirectory.listFiles()?.forEach { oldFile ->
            if (oldFile.isFile && oldFile.lastModified() < System.currentTimeMillis() - EXPORT_TTL_MS) {
                oldFile.delete()
            }
        }
        val timestamp = EXPORT_NAME_FORMAT.format(Instant.now())
        val exportFile = File(exportDirectory, "Morbify_Diagnostic_$timestamp.json")
        exportFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.append("[\n")
            var first = true
            if (logFile.exists()) {
                logFile.useLines(Charsets.UTF_8) { lines ->
                    lines.forEach { line ->
                        val candidate = line.trim()
                        if (candidate.startsWith('{') && candidate.endsWith('}')) {
                            if (!first) writer.append(",\n")
                            writer.append(candidate)
                            first = false
                        }
                    }
                }
            }
            writer.append("\n]\n")
        }
        return exportFile
    }

    private fun trimIfNeeded() {
        if (logFile.length() <= MAX_BYTES && eventCount <= MAX_EVENTS) return
        val lines = logFile.readLines(Charsets.UTF_8)
        val retained = lines.takeLast(RETAINED_EVENTS)
        logFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            retained.forEach { line ->
                writer.append(line)
                writer.newLine()
            }
        }
        eventCount = retained.size
    }

    data class LogStats(val eventCount: Int, val byteCount: Long)

    companion object {
        const val SPOTIFY_PACKAGE = "com.spotify.music"
        private const val PREFERENCES_NAME = "diagnostic_state"
        private const val KEY_ACTIVE = "capture_active"
        private const val KEY_CAPTURE_ID = "capture_id"
        private const val KEY_SEQUENCE = "sequence"
        private const val MAX_BYTES = 2L * 1024L * 1024L
        private const val MAX_EVENTS = 5_000
        private const val RETAINED_EVENTS = 2_500
        private const val EXPORT_TTL_MS = 24L * 60L * 60L * 1_000L
        private val EXPORT_NAME_FORMAT = DateTimeFormatter
            .ofPattern("yyyyMMdd_HHmmss'Z'")
            .withZone(ZoneOffset.UTC)
    }
}
