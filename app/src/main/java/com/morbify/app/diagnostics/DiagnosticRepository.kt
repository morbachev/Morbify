package com.morbify.app.diagnostics

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

object DiagnosticRepository {
    private lateinit var applicationContext: Context
    private lateinit var logStore: DiagnosticLogStore
    private val _state = MutableStateFlow(DiagnosticUiState())
    val state: StateFlow<DiagnosticUiState> = _state.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        if (::applicationContext.isInitialized) return
        applicationContext = context.applicationContext
        logStore = DiagnosticLogStore(applicationContext)
        val stats = logStore.stats()
        _state.value = _state.value.copy(
            notificationAccessGranted = notificationAccessGranted(),
            captureActive = logStore.isActive,
            eventCount = stats.eventCount,
            logBytes = stats.byteCount,
        )
    }

    @Synchronized
    fun refreshNotificationAccess() {
        ensureInitialized()
        _state.value = _state.value.copy(notificationAccessGranted = notificationAccessGranted())
    }

    @Synchronized
    fun startCapture() {
        ensureInitialized()
        logStore.startCapture()
        _state.value = _state.value.copy(captureActive = true, lastError = null)
        record(
            eventType = "capture_started",
            payload = DiagnosticPayload(
                serviceState = if (_state.value.listenerConnected) "connected" else "disconnected",
                detail = "${Build.MANUFACTURER} ${Build.MODEL}; Android API ${Build.VERSION.SDK_INT}",
            ),
        )
    }

    @Synchronized
    fun stopCapture() {
        ensureInitialized()
        record("capture_stopped", payload = DiagnosticPayload())
        logStore.stopCapture()
        refreshStats(captureActive = false)
    }

    @Synchronized
    fun clearLog() {
        ensureInitialized()
        if (logStore.isActive) {
            _state.value = _state.value.copy(lastError = "診断を停止してからログを消去してください")
            return
        }
        logStore.clear()
        _state.value = _state.value.copy(eventCount = 0, logBytes = 0, lastError = null)
    }

    @Synchronized
    fun record(eventType: String, sessionId: String? = null, payload: DiagnosticPayload) {
        ensureInitialized()
        if (!logStore.isActive) return
        logStore.append(eventType, sessionId, payload)
        refreshStats()
    }

    fun isCaptureActive(): Boolean = _state.value.captureActive

    @Synchronized
    fun setListenerConnected(connected: Boolean) {
        ensureInitialized()
        _state.value = _state.value.copy(listenerConnected = connected)
        if (isCaptureActive()) {
            record(
                eventType = if (connected) "listener_connected" else "listener_disconnected",
                payload = DiagnosticPayload(serviceState = if (connected) "connected" else "disconnected"),
            )
        }
    }

    @Synchronized
    fun setSessions(count: Int, currentMedia: CurrentMedia?) {
        ensureInitialized()
        _state.value = _state.value.copy(
            activeSessionCount = count,
            currentMedia = currentMedia,
        )
    }

    @Synchronized
    fun reportError(message: String, recordInCapture: Boolean = true) {
        ensureInitialized()
        val safeMessage = SafeText.text(message) ?: "不明なエラー"
        _state.value = _state.value.copy(lastError = safeMessage)
        if (recordInCapture && isCaptureActive()) {
            record("diagnostic_error", payload = DiagnosticPayload(detail = safeMessage))
        }
    }

    @Synchronized
    fun clearError() {
        _state.value = _state.value.copy(lastError = null)
    }

    @Synchronized
    fun createExport(): File {
        ensureInitialized()
        return logStore.createJsonExport()
    }

    fun exportAuthority(): String {
        ensureInitialized()
        return "${applicationContext.packageName}.files"
    }

    private fun notificationAccessGranted(): Boolean {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val component = ComponentName(applicationContext, SpotifyNotificationListenerService::class.java)
        return manager.isNotificationListenerAccessGranted(component)
    }

    private fun refreshStats(captureActive: Boolean = logStore.isActive) {
        val stats = logStore.stats()
        _state.value = _state.value.copy(
            captureActive = captureActive,
            eventCount = stats.eventCount,
            logBytes = stats.byteCount,
        )
    }

    private fun ensureInitialized() {
        check(::applicationContext.isInitialized) { "DiagnosticRepository is not initialized" }
    }
}
