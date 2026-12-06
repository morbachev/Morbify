package com.morbify.app.cloud

import android.app.Activity
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.morbify.app.cloud.auth.AuthenticationResult
import com.morbify.app.cloud.auth.AuthenticationStage
import com.morbify.app.cloud.auth.AuthenticationStageException
import com.morbify.app.cloud.auth.AuthRequiredException
import com.morbify.app.cloud.auth.CloudPreferences
import com.morbify.app.cloud.auth.CloudSettings
import com.morbify.app.cloud.auth.MicrosoftAuthManager
import com.morbify.app.cloud.auth.SafeAuthDiagnostic
import com.morbify.app.cloud.auth.buildSafeAuthenticationReport
import com.morbify.app.cloud.auth.toSafeAuthDiagnostic
import com.morbify.app.cloud.graph.OneDriveGraphClient
import com.morbify.app.cloud.sync.AccountBindingException
import com.morbify.app.cloud.sync.CloudSyncCoordinator
import com.morbify.app.cloud.sync.RestoreResult
import com.morbify.app.cloud.sync.SafeSyncDiagnostic
import com.morbify.app.cloud.sync.SyncDiagnosticStore
import com.morbify.app.cloud.sync.SyncMetadataStore
import com.morbify.app.cloud.sync.SyncOperation
import com.morbify.app.cloud.sync.SyncRunResult
import com.morbify.app.cloud.sync.buildSafeSyncReport
import com.morbify.app.history.PlaybackHistoryRuntime
import com.morbify.app.history.data.MorbifyDatabaseProvider
import com.morbify.app.history.data.PlaybackHistoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object CloudSyncRuntime {
    private lateinit var applicationContext: Context
    private lateinit var preferences: CloudPreferences
    private lateinit var historyRepository: PlaybackHistoryRepository
    private lateinit var metadataStore: SyncMetadataStore
    private lateinit var syncDiagnosticStore: SyncDiagnosticStore
    private lateinit var authManager: MicrosoftAuthManager
    private lateinit var coordinator: CloudSyncCoordinator
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private val _state = MutableStateFlow(CloudUiState())
    val state: StateFlow<CloudUiState> = _state.asStateFlow()

    @Synchronized
    fun initialize(context: Context) {
        if (::applicationContext.isInitialized) return
        applicationContext = context.applicationContext
        preferences = CloudPreferences(applicationContext)
        syncDiagnosticStore = SyncDiagnosticStore(applicationContext)
        val database = MorbifyDatabaseProvider.get(applicationContext)
        historyRepository = PlaybackHistoryRepository(database)
        metadataStore = SyncMetadataStore(database.syncMetadataDao())
        authManager = MicrosoftAuthManager(applicationContext, preferences)
        coordinator = CloudSyncCoordinator(
            historyRepository = historyRepository,
            metadataStore = metadataStore,
            preferences = preferences,
            authManager = authManager,
            onHistoryChanged = PlaybackHistoryRuntime::refreshCounts,
            onDiagnostic = { diagnostic ->
                syncDiagnosticStore.set(diagnostic)
                _state.update { it.copy(syncDiagnostic = diagnostic) }
            },
        )
        _state.value = _state.value.copy(
            settings = preferences.settings(),
            syncDiagnostic = syncDiagnosticStore.get(),
        )
        scope.launch {
            refreshState()
            scheduleAutomaticSync(updateExisting = false)
        }
    }

    fun saveSettings(settings: CloudSettings) {
        ensureInitialized()
        scope.launch {
            val current = preferences.settings()
            val connected = runCatching { authManager.currentAccount() != null }.getOrDefault(false)
            if (connected && current.clientId != settings.clientId.trim()) {
                publishMessage("Client IDを変更する前にMicrosoftアカウントを切断してください", isError = true)
                return@launch
            }
            if (settings.clientId.isNotBlank() && !CloudPreferences.isValidClientId(settings.clientId)) {
                publishMessage("Client IDはMicrosoft EntraのUUID形式で入力してください", isError = true)
                return@launch
            }
            preferences.saveSettings(settings.copy(clientId = settings.clientId.trim()))
            if (current.clientId != settings.clientId.trim()) authManager.resetConfiguration()
            refreshState(clearMessage = false)
            scheduleAutomaticSync(updateExisting = true)
            publishMessage("設定を保存しました")
        }
    }

    fun connect(activity: Activity) {
        ensureInitialized()
        scope.launch {
            if (!beginOperation(CloudActiveOperation.AUTHENTICATING)) {
                publishMessage("別のOneDrive操作を実行中です")
                return@launch
            }
            try {
                val ownerHash = withContext(Dispatchers.Main) { authManager.connect(activity) }
                authManager.confirmConnectedAccount(ownerHash)
                val session = authManager.acquireTokenSilently()
                if (session.accountOwnerHash != ownerHash) {
                    throw AuthenticationStageException(
                        AuthenticationStage.ACCOUNT_CONFIRMATION,
                        com.morbify.app.cloud.auth.AuthenticationConfigurationException(
                            "ACCOUNT_CHANGED_BEFORE_GRAPH_CONNECTION",
                        ),
                    )
                }
                try {
                    OneDriveGraphClient().appRoot(session.accessToken)
                } catch (exception: Exception) {
                    throw AuthenticationStageException(AuthenticationStage.GRAPH_CONNECTIVITY, exception)
                }
                preferences.setAuthDiagnostic(
                    SafeAuthDiagnostic(
                        occurredAtUtcMs = System.currentTimeMillis(),
                        result = AuthenticationResult.SUCCESS,
                        stage = AuthenticationStage.GRAPH_CONNECTIVITY,
                        errorCode = "OK",
                    ),
                )
                val existingOwner = preferences.ownerHash()
                val hasHistory = historyRepository.allFinalized().isNotEmpty()
                if (existingOwner == null && !hasHistory) preferences.setOwnerHash(ownerHash)
                refreshState(clearMessage = false)
                scheduleAutomaticSync(updateExisting = false)
                publishMessage(
                    if (preferences.ownerHash() == ownerHash) {
                        "OneDriveへ接続しました"
                    } else {
                        "接続しました。ローカル履歴の同期先として確認してください"
                    },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                val diagnostic = exception.toSafeAuthDiagnostic(AuthenticationStage.INTERACTIVE_AUTH)
                preferences.setAuthDiagnostic(diagnostic)
                _state.update { it.copy(authDiagnostic = diagnostic) }
                if (diagnostic.result == AuthenticationResult.CANCELLED) {
                    publishMessage("Microsoftサインインをキャンセルしました（${diagnostic.errorCode}）")
                } else {
                    publishMessage(
                        "接続失敗: ${diagnostic.stage.label}（${diagnostic.errorCode}）",
                        isError = true,
                    )
                }
            } finally {
                endOperation()
            }
        }
    }

    fun confirmAccountBinding() {
        ensureInitialized()
        scope.launch {
            if (_state.value.activeOperation != null) {
                publishMessage("OneDrive操作の完了後にもう一度お試しください")
                return@launch
            }
            val ownerHash = runCatching { authManager.currentOwnerHash() }.getOrNull()
            if (ownerHash == null) {
                publishMessage("Microsoftアカウントへ接続してください", isError = true)
                return@launch
            }
            preferences.setOwnerHash(ownerHash)
            refreshState(clearMessage = false)
            scheduleAutomaticSync(updateExisting = false)
            publishMessage("現在のアカウントを同期先に設定しました")
        }
    }

    fun disconnect() {
        ensureInitialized()
        scope.launch {
            if (!beginOperation(CloudActiveOperation.DISCONNECTING)) {
                publishMessage("別のOneDrive操作を実行中です")
                return@launch
            }
            try {
                authManager.disconnect()
                WorkManager.getInstance(applicationContext).cancelUniqueWork(AUTO_SYNC_WORK_NAME)
                WorkManager.getInstance(applicationContext).cancelUniqueWork(RETRY_SYNC_WORK_NAME)
                refreshState(clearMessage = false)
                publishMessage("OneDrive接続を解除しました。端末内履歴は保持されています")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                publishMessage("OneDrive接続を解除できませんでした", isError = true)
            } finally {
                endOperation()
            }
        }
    }

    fun manualSync() {
        ensureInitialized()
        scope.launch { performSync(SyncOperation.MANUAL, includeConflicts = false, automatic = false) }
    }

    fun recheckConflicts() {
        ensureInitialized()
        scope.launch { performSync(SyncOperation.CONFLICT_RECHECK, includeConflicts = true, automatic = false) }
    }

    fun restore() {
        ensureInitialized()
        scope.launch {
            if (!beginOperation(CloudActiveOperation.RESTORING)) {
                publishMessage("別のOneDrive操作を実行中です")
                return@launch
            }
            try {
                val result = coordinator.restore()
                refreshState(clearMessage = false)
                publishMessage(result.restoreMessage(), result.invalidFiles > 0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: AccountBindingException) {
                metadataStore.failure("account_binding_required", "同期先アカウントの確認が必要です")
                refreshState(clearMessage = false)
                publishMessage("同期先アカウントの確認が必要です", isError = true)
            } catch (_: AuthRequiredException) {
                metadataStore.failure("auth_required", "Microsoftアカウントへ再接続してください")
                refreshState(clearMessage = false)
                publishMessage("Microsoftアカウントへ再接続してください", isError = true)
            } catch (_: Exception) {
                metadataStore.failure("restore_failed", "OneDriveから安全に復元できませんでした")
                refreshState(clearMessage = false)
                publishMessage("OneDriveから安全に復元できませんでした。クラウドデータは変更していません", isError = true)
            } finally {
                endOperation()
            }
        }
    }

    suspend fun runWorkerSync(): SyncRunResult {
        ensureInitialized()
        return performSync(SyncOperation.AUTOMATIC, includeConflicts = false, automatic = true)
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, messageIsError = false) }
    }

    fun safeAuthenticationDiagnosticReport(): String {
        ensureInitialized()
        return buildSafeAuthenticationReport(
            diagnostic = preferences.authDiagnostic(),
            configuration = authManager.configurationSnapshot(),
        )
    }

    fun safeSyncDiagnosticReport(): String {
        ensureInitialized()
        return buildSafeSyncReport(syncDiagnosticStore.get())
    }

    private suspend fun performSync(
        operation: SyncOperation,
        includeConflicts: Boolean,
        automatic: Boolean,
    ): SyncRunResult {
        if (!beginOperation(CloudActiveOperation.SYNCING)) {
            if (!automatic) publishMessage("別のOneDrive操作を実行中です")
            return SyncRunResult.AlreadyRunning
        }
        val result = try {
            coordinator.sync(operation, includeConflicts)
        } finally {
            endOperation()
        }
        refreshState(clearMessage = false)
        if (!automatic) {
            publishMessage(
                result.userMessage(),
                result is SyncRunResult.PermanentFailure || result is SyncRunResult.PartialSuccess,
            )
            when (result) {
                is SyncRunResult.Retry -> scheduleRetry(result.retryAfterSeconds)
                is SyncRunResult.Success, SyncRunResult.NothingToDo -> {
                    // This is a manual call, so it cannot be the retry worker cancelling itself.
                    WorkManager.getInstance(applicationContext).cancelUniqueWork(RETRY_SYNC_WORK_NAME)
                }
                else -> Unit
            }
        }
        return result
    }

    private fun scheduleRetry(retryAfterSeconds: Long?) {
        val state = _state.value
        if (!state.connected || state.accountBindingRequired) return
        val networkType = if (state.settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresCharging(state.settings.chargingOnly)
            .build()
        val delaySeconds = retryAfterSeconds?.coerceIn(30, TimeUnit.HOURS.toSeconds(24))
            ?: TimeUnit.MINUTES.toSeconds(30)
        val request = OneTimeWorkRequestBuilder<OneDriveSyncWorker>()
            .setInputData(workDataOf(WORK_INPUT_NORMAL_SYNC to true))
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            RETRY_SYNC_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private suspend fun refreshState(clearMessage: Boolean = true) {
        val settings = preferences.settings()
        val configured = CloudPreferences.isValidClientId(settings.clientId)
        val currentOwner = if (configured) runCatching { authManager.currentOwnerHash() }.getOrNull() else null
        val metadata = metadataStore.get()
        _state.update { prior ->
            prior.copy(
                settings = settings,
                configured = configured,
                connected = currentOwner != null,
                accountBindingRequired = currentOwner != null && preferences.ownerHash() != currentOwner,
                lastAttemptAtUtcMs = metadata.lastAttemptAtUtcMs,
                lastSuccessAtUtcMs = metadata.lastSuccessAtUtcMs,
                lastRestoreAtUtcMs = metadata.lastRestoreAtUtcMs,
                persistentErrorCode = metadata.lastErrorCode,
                persistentErrorMessage = metadata.lastErrorMessage,
                authDiagnostic = preferences.authDiagnostic(),
                syncDiagnostic = syncDiagnosticStore.get(),
                message = if (clearMessage) null else prior.message,
                messageIsError = if (clearMessage) false else prior.messageIsError,
            )
        }
    }

    private fun scheduleAutomaticSync(updateExisting: Boolean) {
        val state = _state.value
        val workManager = WorkManager.getInstance(applicationContext)
        if (!state.settings.automaticSync || !state.connected || state.accountBindingRequired) {
            workManager.cancelUniqueWork(AUTO_SYNC_WORK_NAME)
            return
        }
        val networkType = if (state.settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresCharging(state.settings.chargingOnly)
            .build()
        val request = PeriodicWorkRequestBuilder<OneDriveSyncWorker>(
            24,
            TimeUnit.HOURS,
            1,
            TimeUnit.HOURS,
        )
            .setInitialDelay(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(
            AUTO_SYNC_WORK_NAME,
            if (updateExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    private fun beginOperation(operation: CloudActiveOperation): Boolean {
        if (!operationMutex.tryLock()) return false
        _state.update { it.copy(activeOperation = operation) }
        return true
    }

    private fun endOperation() {
        _state.update { it.copy(activeOperation = null) }
        operationMutex.unlock()
    }

    private fun publishMessage(message: String, isError: Boolean = false) {
        _state.update { it.copy(message = message.take(512), messageIsError = isError) }
    }

    private fun SyncRunResult.userMessage(): String = when (this) {
        is SyncRunResult.Success -> summary.successMessage()
        is SyncRunResult.PartialSuccess -> message
        is SyncRunResult.Retry -> message
        is SyncRunResult.AuthRequired -> message
        is SyncRunResult.AccountBindingRequired -> message
        is SyncRunResult.PermanentFailure -> message
        SyncRunResult.AlreadyRunning -> "別のOneDrive操作を実行中です"
        SyncRunResult.NothingToDo -> "新しい未同期履歴はありません"
    }

    private fun com.morbify.app.cloud.sync.SyncSummary.successMessage(): String =
        "同期完了: 新規${newlyUploadedRecords}件、確認済み${confirmedExistingRecords}件、" +
            "残り未同期${remainingUnsynced}件、競合${remainingConflicts}件"

    private fun RestoreResult.restoreMessage(): String = buildString {
        append("復元完了: 追加${inserted}件、既存${unchanged}件、競合${conflicts}件")
        if (resolvedConflicts > 0) append("、競合解消${resolvedConflicts}件")
        if (invalidFiles > 0) append("、不正ファイル${invalidFiles}件は除外")
    }

    private fun ensureInitialized() {
        check(::applicationContext.isInitialized) { "CloudSyncRuntime is not initialized" }
    }

    const val AUTO_SYNC_WORK_NAME = "morbify_onedrive_sync_24h"
    const val RETRY_SYNC_WORK_NAME = "morbify_onedrive_sync_retry"
    const val WORK_INPUT_NORMAL_SYNC = "normal_sync"
}

enum class CloudActiveOperation(val label: String) {
    AUTHENTICATING("認証中"),
    SYNCING("同期中"),
    RESTORING("復元中"),
    DISCONNECTING("切断中"),
}

data class CloudUiState(
    val settings: CloudSettings = CloudSettings("", automaticSync = true, wifiOnly = false, chargingOnly = false),
    val configured: Boolean = false,
    val connected: Boolean = false,
    val accountBindingRequired: Boolean = false,
    val activeOperation: CloudActiveOperation? = null,
    val lastAttemptAtUtcMs: Long? = null,
    val lastSuccessAtUtcMs: Long? = null,
    val lastRestoreAtUtcMs: Long? = null,
    val persistentErrorCode: String? = null,
    val persistentErrorMessage: String? = null,
    val authDiagnostic: SafeAuthDiagnostic? = null,
    val syncDiagnostic: SafeSyncDiagnostic? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
) {
    val isBusy: Boolean get() = activeOperation != null
}
