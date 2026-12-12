package com.morbify.app.diagnostics

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.morbify.app.history.PlaybackHistoryRuntime
import com.morbify.app.history.domain.BoundaryReason
import com.morbify.app.history.domain.ObservedPlaybackState
import com.morbify.app.history.domain.PlaybackObservation
import com.morbify.app.history.domain.TrackDescriptor
import com.morbify.app.history.domain.withSpotifyLocalUriFallback
import java.util.UUID

internal class SpotifySessionCoordinator(
    private val context: Context,
    private val listenerComponent: ComponentName,
) {
    private val mediaSessionManager = context.getSystemService(MediaSessionManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val trackedControllers = linkedMapOf<MediaSession.Token, TrackedController>()
    private var primarySessionToken: MediaSession.Token? = null
    private val checkpointRunnable = object : Runnable {
        override fun run() {
            val controller = primaryController() ?: return
            if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                submitHistoryObservation(controller)
                mainHandler.postDelayed(this, PLAYING_CHECKPOINT_INTERVAL_MS)
            }
        }
    }

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            applyActiveSessions(controllers.orEmpty())
        }

    fun start() {
        mediaSessionManager.addOnActiveSessionsChangedListener(
            sessionsChangedListener,
            listenerComponent,
            mainHandler,
        )
        refreshActiveSessions()
    }

    fun stop() {
        mainHandler.removeCallbacks(checkpointRunnable)
        runCatching {
            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        }
        val primary = primaryController()
        trackedControllers.values.toList().forEach { tracked ->
            detach(
                tracked = tracked,
                eventType = "coordinator_stopped",
                interruptHistory = tracked.controller == primary,
                interruptionReason = BoundaryReason.SERVICE_DISCONNECTED,
            )
        }
        trackedControllers.clear()
        primarySessionToken = null
        DiagnosticRepository.setSessions(0, null)
    }

    fun refreshActiveSessions() {
        try {
            applyActiveSessions(mediaSessionManager.getActiveSessions(listenerComponent))
        } catch (securityException: SecurityException) {
            DiagnosticRepository.reportError(
                "通知アクセスが許可されていないためMediaSessionを取得できません",
            )
        } catch (exception: RuntimeException) {
            DiagnosticRepository.reportError("MediaSession取得失敗: ${exception.javaClass.simpleName}")
        }
    }

    fun captureSnapshot() {
        refreshActiveSessions()
        if (DiagnosticRepository.isCaptureActive()) {
            trackedControllers.values.forEach { tracked ->
                recordDiagnostic("manual_session_snapshot", tracked) {
                    payloadFor(tracked.controller)
                }
            }
        }
        submitHistoryObservation(primaryController())
    }

    fun sessionIdFor(token: MediaSession.Token?): String? = token?.let { trackedControllers[it]?.sessionId }

    private fun applyActiveSessions(controllers: List<MediaController>) {
        val spotifyControllers = controllers.filter { it.packageName == DiagnosticLogStore.SPOTIFY_PACKAGE }
        val activeTokens = spotifyControllers.mapTo(mutableSetOf()) { it.sessionToken }
        val previousPrimary = primaryController()

        trackedControllers.values
            .filter { it.controller.sessionToken !in activeTokens }
            .toList()
            .forEach { tracked ->
                trackedControllers.remove(tracked.controller.sessionToken)
                if (primarySessionToken == tracked.controller.sessionToken) primarySessionToken = null
                detach(
                    tracked = tracked,
                    eventType = "active_session_removed",
                    interruptHistory = tracked.controller == previousPrimary,
                    interruptionReason = BoundaryReason.SESSION_INTERRUPTED,
                )
            }

        spotifyControllers.forEach { controller ->
            if (trackedControllers[controller.sessionToken] == null) {
                attach(controller)
            }
        }
        publishCurrentMedia()
        scheduleCheckpoint()
    }

    private fun attach(controller: MediaController) {
        val sessionId = UUID.randomUUID().toString()
        lateinit var tracked: TrackedController
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                recordControllerEvent("metadata_changed", tracked, metadata = metadata)
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                recordControllerEvent("playback_state_changed", tracked, state = state)
            }

            override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) {
                recordControllerEvent("audio_info_changed", tracked)
            }

            override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) {
                recordControllerEvent(
                    "queue_changed",
                    tracked,
                    detail = "queue_item_count=${queue?.size ?: 0}",
                )
            }

            override fun onSessionEvent(event: String, extras: Bundle?) {
                recordControllerEvent(
                    "session_event",
                    tracked,
                    detail = if (DiagnosticRepository.isCaptureActive()) {
                        "event=${SafeText.text(event)}; extras_not_recorded"
                    } else {
                        null
                    },
                )
            }

            override fun onExtrasChanged(extras: Bundle?) {
                recordControllerEvent("session_extras_changed", tracked, detail = "extras_not_recorded")
            }

            override fun onSessionDestroyed() {
                recordDiagnostic("session_destroyed", tracked) { payloadFor(tracked.controller) }
                val wasPrimary = tracked.controller == primaryController()
                trackedControllers.remove(tracked.controller.sessionToken)
                runCatching { tracked.controller.unregisterCallback(this) }
                if (wasPrimary) {
                    PlaybackHistoryRuntime.interrupt(BoundaryReason.SESSION_INTERRUPTED)
                }
                publishCurrentMedia()
                scheduleCheckpoint()
            }
        }
        tracked = TrackedController(controller, sessionId, callback)
        trackedControllers[controller.sessionToken] = tracked
        controller.registerCallback(callback, mainHandler)
        recordDiagnostic("active_session_added", tracked) { payloadFor(controller) }
        if (controller == primaryController()) submitHistoryObservation(controller)
        scheduleCheckpoint()
    }

    private fun detach(
        tracked: TrackedController,
        eventType: String,
        interruptHistory: Boolean,
        interruptionReason: String,
    ) {
        recordDiagnostic(eventType, tracked) { payloadFor(tracked.controller) }
        runCatching { tracked.controller.unregisterCallback(tracked.callback) }
        if (interruptHistory) PlaybackHistoryRuntime.interrupt(interruptionReason)
    }

    private fun recordControllerEvent(
        eventType: String,
        tracked: TrackedController,
        metadata: MediaMetadata? = tracked.controller.metadata,
        state: PlaybackState? = tracked.controller.playbackState,
        detail: String? = null,
    ) {
        recordDiagnostic(eventType, tracked) {
            payloadFor(tracked.controller, metadata, state).copy(detail = detail)
        }
        if (tracked.controller == primaryController()) {
            submitHistoryObservation(tracked.controller, metadata, state)
        }
        publishCurrentMedia()
        scheduleCheckpoint()
    }

    private fun publishCurrentMedia() {
        val current = primaryController()
        val media = current?.let { controller ->
            val metadata = controller.metadata
            val info = controller.playbackInfo
            val descriptor = TrackDescriptor(
                trackName = SafeText.text(metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)),
                artistName = SafeText.text(metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)),
                albumName = SafeText.text(metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)),
                albumArtistName = SafeText.text(metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)),
                mediaId = SafeText.mediaIdentifier(metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
                    ?.takeUnless { it.startsWith("[redacted-") },
                durationMs = metadata?.longOrNull(MediaMetadata.METADATA_KEY_DURATION),
            ).withSpotifyLocalUriFallback()
            CurrentMedia(
                trackName = descriptor.trackName,
                artistName = descriptor.artistName,
                albumName = descriptor.albumName,
                albumArtistName = descriptor.albumArtistName,
                playbackState = playbackStateName(controller.playbackState?.state),
                isLocalPlayback = info.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL,
            )
        }
        DiagnosticRepository.setSessions(trackedControllers.size, media)
    }

    private fun primaryController(): MediaController? {
        primarySessionToken?.let { token ->
            trackedControllers[token]?.controller?.let { controller ->
                if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) return controller
            }
        }
        val selected = trackedControllers.values
            .map { it.controller }
            .firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: trackedControllers.values.firstOrNull()?.controller
        primarySessionToken = selected?.sessionToken
        return selected
    }

    private fun scheduleCheckpoint() {
        mainHandler.removeCallbacks(checkpointRunnable)
        if (primaryController()?.playbackState?.state == PlaybackState.STATE_PLAYING) {
            mainHandler.postDelayed(checkpointRunnable, PLAYING_CHECKPOINT_INTERVAL_MS)
        }
    }

    private fun submitHistoryObservation(
        controller: MediaController?,
        metadata: MediaMetadata? = controller?.metadata,
        state: PlaybackState? = controller?.playbackState,
    ) {
        controller ?: return
        val currentMetadata = controller.metadata
        val currentState = controller.playbackState
        val rawMediaId = currentMetadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        val safeMediaId = SafeText.mediaIdentifier(rawMediaId)
            ?.takeUnless { it.startsWith("[redacted-") }
        PlaybackHistoryRuntime.submit(
            PlaybackObservation(
                wallClockMs = System.currentTimeMillis(),
                elapsedRealtimeMs = SystemClock.elapsedRealtime(),
                stateUpdatedElapsedMs = state?.lastPositionUpdateTime,
                track = TrackDescriptor(
                    trackName = SafeText.text(currentMetadata?.getString(MediaMetadata.METADATA_KEY_TITLE)),
                    artistName = SafeText.text(currentMetadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)),
                    albumName = SafeText.text(currentMetadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)),
                    albumArtistName = SafeText.text(currentMetadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)),
                    mediaId = safeMediaId,
                    durationMs = currentMetadata?.longOrNull(MediaMetadata.METADATA_KEY_DURATION),
                ).withSpotifyLocalUriFallback(),
                state = observedState(currentState?.state),
                positionMs = currentState?.position?.takeIf { it >= 0L },
                speed = currentState?.playbackSpeed ?: 0f,
                queueId = currentState?.activeQueueItemId
                    ?.takeUnless { it == MediaSession.QueueItem.UNKNOWN_ID.toLong() },
                playbackType = playbackTypeName(controller.playbackInfo.playbackType),
                airplaneMode = Settings.Global.getInt(
                    context.contentResolver,
                    Settings.Global.AIRPLANE_MODE_ON,
                    0,
                ) == 1,
            ),
        )
    }

    private fun payloadFor(
        controller: MediaController,
        metadata: MediaMetadata? = controller.metadata,
        state: PlaybackState? = controller.playbackState,
    ): DiagnosticPayload {
        val info = controller.playbackInfo
        val attributes = info.audioAttributes
        return DiagnosticPayload(
            trackName = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            artistName = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            albumName = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
            albumArtistName = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
            mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
            mediaUri = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI),
            durationMs = metadata?.longOrNull(MediaMetadata.METADATA_KEY_DURATION),
            playbackState = playbackStateName(state?.state),
            positionMs = state?.position,
            playbackUpdateElapsedMs = state?.lastPositionUpdateTime,
            speed = state?.playbackSpeed,
            actions = state?.actions,
            activeQueueItemId = state?.activeQueueItemId
                ?.takeUnless { it == MediaSession.QueueItem.UNKNOWN_ID.toLong() },
            playbackType = playbackTypeName(info.playbackType),
            volumeControl = info.volumeControl,
            currentVolume = info.currentVolume,
            maxVolume = info.maxVolume,
            audioUsage = attributes?.usage,
            audioContentType = attributes?.contentType,
        )
    }

    private fun MediaMetadata.longOrNull(key: String): Long? =
        if (containsKey(key)) getLong(key) else null

    private inline fun recordDiagnostic(
        eventType: String,
        tracked: TrackedController,
        payload: () -> DiagnosticPayload,
    ) {
        if (!DiagnosticRepository.isCaptureActive()) return
        DiagnosticRepository.record(eventType, tracked.sessionId, payload())
    }

    private data class TrackedController(
        val controller: MediaController,
        val sessionId: String,
        val callback: MediaController.Callback,
    )

    companion object {
        private const val PLAYING_CHECKPOINT_INTERVAL_MS = 60_000L

        private fun observedState(state: Int?): ObservedPlaybackState = when (state) {
            PlaybackState.STATE_PLAYING -> ObservedPlaybackState.PLAYING
            PlaybackState.STATE_PAUSED -> ObservedPlaybackState.PAUSED
            PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> ObservedPlaybackState.BUFFERING
            PlaybackState.STATE_STOPPED -> ObservedPlaybackState.STOPPED
            PlaybackState.STATE_NONE, null -> ObservedPlaybackState.NONE
            else -> ObservedPlaybackState.OTHER
        }

        internal fun playbackStateName(state: Int?): String? = when (state) {
            null -> null
            PlaybackState.STATE_NONE -> "none"
            PlaybackState.STATE_STOPPED -> "stopped"
            PlaybackState.STATE_PAUSED -> "paused"
            PlaybackState.STATE_PLAYING -> "playing"
            PlaybackState.STATE_FAST_FORWARDING -> "fast_forwarding"
            PlaybackState.STATE_REWINDING -> "rewinding"
            PlaybackState.STATE_BUFFERING -> "buffering"
            PlaybackState.STATE_ERROR -> "error"
            PlaybackState.STATE_CONNECTING -> "connecting"
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> "skipping_to_previous"
            PlaybackState.STATE_SKIPPING_TO_NEXT -> "skipping_to_next"
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> "skipping_to_queue_item"
            else -> "unknown_$state"
        }

        internal fun playbackTypeName(type: Int?): String? = when (type) {
            null -> null
            MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL -> "local"
            MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE -> "remote"
            else -> "unknown_$type"
        }
    }
}
