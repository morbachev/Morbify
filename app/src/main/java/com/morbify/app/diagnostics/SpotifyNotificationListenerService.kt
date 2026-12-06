package com.morbify.app.diagnostics

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.session.MediaSession
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.lang.ref.WeakReference

class SpotifyNotificationListenerService : NotificationListenerService() {
    private lateinit var coordinator: SpotifySessionCoordinator
    private var connected = false

    override fun onCreate() {
        super.onCreate()
        DiagnosticRepository.initialize(applicationContext)
        coordinator = SpotifySessionCoordinator(
            context = this,
            listenerComponent = ComponentName(this, javaClass),
        )
        currentService = WeakReference(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        reconnectPending = false
        if (connected) {
            coordinator.refreshActiveSessions()
            return
        }
        connected = true
        DiagnosticRepository.refreshNotificationAccess()
        DiagnosticRepository.setListenerConnected(true)
        coordinator.start()
        if (DiagnosticRepository.isCaptureActive()) {
            captureActiveSpotifyNotifications("notification_snapshot")
        }
    }

    override fun onListenerDisconnected() {
        coordinator.stop()
        connected = false
        DiagnosticRepository.setListenerConnected(false)
        requestAutomaticReconnect()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != DiagnosticLogStore.SPOTIFY_PACKAGE) return
        recordNotification("notification_posted", sbn, removalReason = null)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        reason: Int,
    ) {
        if (sbn.packageName != DiagnosticLogStore.SPOTIFY_PACKAGE) return
        recordNotification("notification_removed", sbn, removalReason = reason)
    }

    override fun onDestroy() {
        if (connected) {
            coordinator.stop()
            DiagnosticRepository.setListenerConnected(false)
        }
        currentService?.clear()
        currentService = null
        super.onDestroy()
    }

    private fun recordNotification(
        eventType: String,
        sbn: StatusBarNotification,
        removalReason: Int?,
    ) {
        if (!DiagnosticRepository.isCaptureActive()) return
        val notification = sbn.notification
        val token = notification.extras.getParcelable(
            Notification.EXTRA_MEDIA_SESSION,
            MediaSession.Token::class.java,
        )
        if (token == null && notification.category != Notification.CATEGORY_TRANSPORT) return
        DiagnosticRepository.record(
            eventType = eventType,
            sessionId = coordinator.sessionIdFor(token),
            payload = DiagnosticPayload(
                notificationTitle = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                notificationText = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                notificationSubText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
                notificationRemovalReason = removalReason,
                detail = "ongoing=${sbn.isOngoing}; has_media_session=${token != null}",
            ),
        )
    }

    private fun captureActiveSpotifyNotifications(eventType: String) {
        if (!DiagnosticRepository.isCaptureActive()) return
        val notifications = runCatching { activeNotifications.orEmpty() }
            .getOrElse { exception ->
                DiagnosticRepository.reportError(
                    "通知スナップショット取得失敗: ${exception.javaClass.simpleName}",
                )
                emptyArray()
            }
        notifications
            .filter { it.packageName == DiagnosticLogStore.SPOTIFY_PACKAGE }
            .forEach { recordNotification(eventType, it, removalReason = null) }
    }

    private fun captureSnapshot() {
        if (!connected) return
        coordinator.captureSnapshot()
        captureActiveSpotifyNotifications("manual_notification_snapshot")
    }

    private fun requestAutomaticReconnect() {
        val manager = getSystemService(NotificationManager::class.java)
        val component = ComponentName(this, javaClass)
        if (!manager.isNotificationListenerAccessGranted(component)) return
        val now = SystemClock.elapsedRealtime()
        synchronized(reconnectLock) {
            if (reconnectPending || !NotificationRebindThrottle.shouldRequest(lastReconnectRequestAt, now)) return
            lastReconnectRequestAt = now
            reconnectPending = true
        }
        runCatching { requestRebind(component) }
            .onFailure { synchronized(reconnectLock) { reconnectPending = false } }
    }

    companion object {
        private val reconnectLock = Any()
        @Volatile
        private var lastReconnectRequestAt = Long.MIN_VALUE
        @Volatile
        private var reconnectPending = false

        @Volatile
        private var currentService: WeakReference<SpotifyNotificationListenerService>? = null

        fun requestSnapshot() {
            currentService?.get()?.captureSnapshot()
        }

        fun requestReconnect(context: Context) {
            val component = ComponentName(context, SpotifyNotificationListenerService::class.java)
            requestRebind(component)
        }
    }
}

internal object NotificationRebindThrottle {
    const val COOLDOWN_MS = 15_000L

    fun shouldRequest(lastRequestAt: Long, now: Long): Boolean =
        lastRequestAt == Long.MIN_VALUE || now - lastRequestAt >= COOLDOWN_MS
}
