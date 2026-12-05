package com.morbify.app.diagnostics

data class DiagnosticUiState(
    val notificationAccessGranted: Boolean = false,
    val listenerConnected: Boolean = false,
    val captureActive: Boolean = false,
    val eventCount: Int = 0,
    val logBytes: Long = 0,
    val activeSessionCount: Int = 0,
    val currentMedia: CurrentMedia? = null,
    val lastError: String? = null,
)

data class CurrentMedia(
    val trackName: String?,
    val artistName: String?,
    val albumName: String?,
    val albumArtistName: String?,
    val playbackState: String?,
    val isLocalPlayback: Boolean?,
)

data class DiagnosticPayload(
    val serviceState: String? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val albumArtistName: String? = null,
    val mediaId: String? = null,
    val mediaUri: String? = null,
    val durationMs: Long? = null,
    val playbackState: String? = null,
    val positionMs: Long? = null,
    val playbackUpdateElapsedMs: Long? = null,
    val speed: Float? = null,
    val actions: Long? = null,
    val activeQueueItemId: Long? = null,
    val playbackType: String? = null,
    val volumeControl: Int? = null,
    val currentVolume: Int? = null,
    val maxVolume: Int? = null,
    val audioUsage: Int? = null,
    val audioContentType: Int? = null,
    val notificationTitle: String? = null,
    val notificationText: String? = null,
    val notificationSubText: String? = null,
    val notificationRemovalReason: Int? = null,
    val detail: String? = null,
)
