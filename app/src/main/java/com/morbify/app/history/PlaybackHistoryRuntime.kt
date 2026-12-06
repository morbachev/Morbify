package com.morbify.app.history

import android.content.Context
import android.os.SystemClock
import com.morbify.app.history.data.HistoryCounts
import com.morbify.app.history.data.MorbifyDatabaseProvider
import com.morbify.app.history.data.PlaybackHistoryCollector
import com.morbify.app.history.data.PlaybackHistoryRepository
import com.morbify.app.history.domain.PlaybackObservation
import com.morbify.app.history.export.HistoryExportFormat
import com.morbify.app.history.export.HistoryExportRange
import com.morbify.app.history.export.HistoryExportResult
import com.morbify.app.history.export.HistoryJsonExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PlaybackHistoryRuntime {
    private lateinit var applicationContext: Context
    private lateinit var collector: PlaybackHistoryCollector
    private lateinit var exporter: HistoryJsonExporter
    private lateinit var repository: PlaybackHistoryRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        if (::applicationContext.isInitialized) return
        applicationContext = context.applicationContext
        val database = MorbifyDatabaseProvider.get(applicationContext)
        repository = PlaybackHistoryRepository(database)
        exporter = HistoryJsonExporter(applicationContext, repository)
        collector = PlaybackHistoryCollector(
            repository = repository,
            scope = scope,
            onCountsChanged = ::publishCounts,
            onError = { throwable ->
                _state.value = _state.value.copy(
                    lastError = "履歴保存エラー: ${throwable.javaClass.simpleName}",
                )
            },
        )
    }

    fun submit(observation: PlaybackObservation) {
        ensureInitialized()
        collector.submit(observation)
    }

    fun interrupt(reason: String) {
        ensureInitialized()
        collector.interrupt(
            wallClockMs = System.currentTimeMillis(),
            elapsedRealtimeMs = SystemClock.elapsedRealtime(),
            reason = reason,
        )
    }

    suspend fun export(
        format: HistoryExportFormat,
        range: HistoryExportRange = HistoryExportRange.all(),
    ): HistoryExportResult {
        ensureInitialized()
        return exporter.export(format, range)
    }

    fun exportAuthority(): String {
        ensureInitialized()
        return "${applicationContext.packageName}.files"
    }

    fun clearError() {
        _state.value = _state.value.copy(lastError = null)
    }

    fun reportError(message: String) {
        _state.value = _state.value.copy(lastError = message.take(512))
    }

    suspend fun refreshCounts() {
        ensureInitialized()
        publishCounts(repository.counts())
    }

    private fun publishCounts(counts: HistoryCounts) {
        _state.value = _state.value.copy(
            finalizedCount = counts.finalized,
            syncedCount = counts.synced,
            unsyncedCount = counts.unsynced,
            conflictCount = counts.conflict,
            inProgressCount = counts.inProgress,
            lastError = null,
        )
    }

    private fun ensureInitialized() {
        check(::applicationContext.isInitialized) { "PlaybackHistoryRuntime is not initialized" }
    }
}

data class HistoryUiState(
    val finalizedCount: Int = 0,
    val syncedCount: Int = 0,
    val unsyncedCount: Int = 0,
    val conflictCount: Int = 0,
    val inProgressCount: Int = 0,
    val lastError: String? = null,
)
