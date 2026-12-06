package com.morbify.app.cloud.sync

import com.morbify.app.cloud.auth.AuthRequiredException
import com.morbify.app.cloud.auth.CloudPreferences
import com.morbify.app.cloud.auth.MicrosoftAuthManager
import com.morbify.app.cloud.graph.GraphFailure
import com.morbify.app.cloud.graph.GraphResponseTooLargeException
import com.morbify.app.cloud.graph.GraphStage
import com.morbify.app.cloud.graph.OneDriveGraphClient
import com.morbify.app.cloud.graph.UploadResult
import com.morbify.app.history.data.PlaybackHistoryRepository
import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

class CloudSyncCoordinator(
    private val historyRepository: PlaybackHistoryRepository,
    private val metadataStore: SyncMetadataStore,
    private val preferences: CloudPreferences,
    private val authManager: MicrosoftAuthManager,
    private val graph: OneDriveGraphClient = OneDriveGraphClient(),
    private val onHistoryChanged: suspend () -> Unit = {},
    private val onDiagnostic: (SafeSyncDiagnostic) -> Unit = {},
) {
    private val mutex = Mutex()

    suspend fun sync(
        operation: SyncOperation,
        includeConflicts: Boolean = false,
    ): SyncRunResult = mutex.withLock {
        val now = System.currentTimeMillis()
        val metadata = metadataStore.get()
        metadata.retryNotBeforeUtcMs?.takeIf { it > now }?.let { retryAt ->
            val waitSeconds = ((retryAt - now + 999L) / 1_000L).coerceAtLeast(1L)
            emitDiagnostic(
                operation = operation,
                outcome = SyncOutcome.WAITING,
                stage = "precheck",
                code = "server_retry_after_wait",
                retryAfterSeconds = waitSeconds,
            )
            return SyncRunResult.Retry(
                code = "server_retry_after_wait",
                message = "Microsoft Graphの指定時刻まで再試行を待機しています",
                retryAfterSeconds = waitSeconds,
            )
        }

        val states = if (includeConflicts) {
            listOf(SyncState.UNSYNCED, SyncState.CONFLICT)
        } else {
            listOf(SyncState.UNSYNCED)
        }
        val candidates = historyRepository.recordsForSyncStates(states)
        if (candidates.isEmpty()) {
            val counts = historyRepository.counts()
            emitDiagnostic(
                operation = operation,
                outcome = SyncOutcome.SUCCESS,
                stage = "precheck",
                code = "nothing_to_do",
                summary = SyncSummary(
                    remainingUnsynced = counts.unsynced,
                    remainingConflicts = counts.conflict,
                ),
            )
            return SyncRunResult.NothingToDo
        }
        val months = candidates.map(CloudMonth::from).toSortedSet()
        metadataStore.attempt(now)

        val session = try {
            authManager.acquireTokenSilently()
        } catch (cancelled: CancellationException) {
            emitDiagnostic(operation, SyncOutcome.CANCELLED, "token", "cancelled")
            throw cancelled
        } catch (_: AuthRequiredException) {
            metadataStore.failure("auth_required", "Microsoftアカウントへ再接続してください")
            emitDiagnostic(operation, SyncOutcome.AUTH_REQUIRED, "token", "auth_required")
            return SyncRunResult.AuthRequired("Microsoftアカウントへ再接続してください")
        } catch (_: Exception) {
            metadataStore.failure("auth_error", "Microsoft認証を確認できませんでした")
            emitDiagnostic(operation, SyncOutcome.AUTH_REQUIRED, "token", "auth_error")
            return SyncRunResult.AuthRequired("Microsoft認証を確認できませんでした")
        }
        if (preferences.ownerHash() != session.accountOwnerHash) {
            metadataStore.failure("account_binding_required", "同期先アカウントの確認が必要です")
            emitDiagnostic(operation, SyncOutcome.PERMANENT_FAILURE, "account_binding", "account_binding_required")
            return SyncRunResult.AccountBindingRequired("同期先アカウントの確認が必要です")
        }

        var summary = SyncSummary()
        var currentStage = "approot"
        return try {
            val root = graph.appRoot(session.accessToken)
            val yearFolders = mutableMapOf<String, String>()
            months.forEach { month ->
                val range = month.utcRange()
                val monthRecords = historyRepository.finalizedInRange(range.first, range.second)
                if (monthRecords.isEmpty()) return@forEach
                try {
                    currentStage = "list_children"
                    val yearFolderId = yearFolders[month.yearFolder] ?: graph
                        .ensureYearFolder(session.accessToken, root.id, month.yearFolder)
                        .id
                        .also { yearFolders[month.yearFolder] = it }
                    val result = syncMonthWithConflictRetry(
                        accessToken = session.accessToken,
                        yearFolderId = yearFolderId,
                        month = month,
                        localRecords = monthRecords,
                    )
                    currentStage = "db_update"
                    summary = applyMonthResult(summary, result, monthRecords)
                    onHistoryChanged()
                } catch (_: CorruptCloudDataException) {
                    summary = summary.copy(invalidFiles = summary.invalidFiles + 1)
                } catch (_: GraphResponseTooLargeException) {
                    summary = summary.copy(invalidFiles = summary.invalidFiles + 1)
                }
            }

            val counts = historyRepository.counts()
            summary = summary.copy(
                remainingUnsynced = counts.unsynced,
                remainingConflicts = counts.conflict,
            )
            onHistoryChanged()
            if (summary.invalidFiles > 0) {
                metadataStore.failure(
                    "cloud_data_invalid",
                    "一部の月別JSONが不正なため、その月を上書きしませんでした",
                )
                emitDiagnostic(
                    operation,
                    SyncOutcome.PARTIAL,
                    "merge",
                    "cloud_data_invalid",
                    summary = summary,
                )
                SyncRunResult.PartialSuccess(
                    summary,
                    "cloud_data_invalid",
                    "正常な月は同期しましたが、不正な月別JSONは上書きしていません",
                )
            } else {
                metadataStore.success(System.currentTimeMillis())
                emitDiagnostic(operation, SyncOutcome.SUCCESS, "db_update", "ok", summary = summary)
                SyncRunResult.Success(summary)
            }
        } catch (cancelled: CancellationException) {
            emitDiagnostic(operation, SyncOutcome.CANCELLED, "cancelled", "cancelled", summary = summary)
            throw cancelled
        } catch (failure: GraphFailure) {
            failure.toSyncResult(operation, summary)
        } catch (_: Exception) {
            metadataStore.failure("sync_unexpected", "同期中に予期しないエラーが発生しました")
            val counts = historyRepository.counts()
            summary = summary.copy(
                remainingUnsynced = counts.unsynced,
                remainingConflicts = counts.conflict,
            )
            emitDiagnostic(
                operation,
                SyncOutcome.RETRY,
                currentStage,
                "sync_unexpected",
                summary = summary,
            )
            SyncRunResult.Retry(
                "sync_unexpected",
                "同期できませんでした。再試行予定です",
                summary = summary,
            )
        }
    }

    suspend fun restore(): RestoreResult = mutex.withLock {
        val operation = SyncOperation.RESTORE
        val now = System.currentTimeMillis()
        metadataStore.attempt(now)
        try {
            val session = authManager.acquireTokenSilently()
            if (preferences.ownerHash() != session.accountOwnerHash) throw AccountBindingException()
            val root = graph.appRoot(session.accessToken)
            val remoteById = linkedMapOf<String, ParsedCloudRecord>()
            var invalidFiles = 0
            graph.listChildren(session.accessToken, root.id)
                .filter { it.isFolder && it.name.matches(Regex("\\d{4}")) }
                .sortedBy { it.name }
                .forEach { yearFolder ->
                    graph.listChildren(session.accessToken, yearFolder.id)
                        .filter { !it.isFolder && CloudMonth.parse(yearFolder.name, it.name) != null }
                        .sortedBy { it.name }
                        .forEach { file ->
                            val records = try {
                                CloudHistoryMerger.parseDocumentsForRestore(
                                    graph.download(session.accessToken, file.id),
                                )
                            } catch (_: CorruptCloudDataException) {
                                invalidFiles += 1
                                return@forEach
                            } catch (_: GraphResponseTooLargeException) {
                                invalidFiles += 1
                                return@forEach
                            }
                            if (records.any { it.record.recordId in remoteById }) {
                                invalidFiles += 1
                                return@forEach
                            }
                            records.forEach { remoteById[it.record.recordId] = it }
                        }
                }
            val existing = historyRepository.recordsByIds(remoteById.keys)
            val newRecords = mutableListOf<PlaybackRecordEntity>()
            val matchingExistingRecords = mutableListOf<PlaybackRecordEntity>()
            val conflictingIds = mutableSetOf<String>()
            val resolvedConflictIds = mutableSetOf<String>()
            val conflictFieldNames = mutableSetOf<String>()
            var unchanged = 0
            remoteById.forEach { (id, remoteDocument) ->
                val remote = remoteDocument.record
                val local = existing[id]
                when {
                    local?.recordingStatus == RecordingStatus.IN_PROGRESS -> Unit
                    local == null -> newRecords += remote
                    CloudHistoryMerger.sameRecord(remoteDocument, local) -> {
                        unchanged += 1
                        if (local.syncState == SyncState.UNSYNCED || local.syncState == SyncState.CONFLICT) {
                            matchingExistingRecords += local
                        }
                        if (local.syncState == SyncState.CONFLICT) resolvedConflictIds += id
                    }
                    else -> {
                        conflictingIds += id
                        conflictFieldNames += CloudHistoryMerger.differenceFields(remoteDocument, local)
                    }
                }
            }
            val inserted = historyRepository.insertRestored(newRecords)
            val synchronizedIds = historyRepository.markSyncedIfUnchanged(matchingExistingRecords)
            val actuallyResolvedConflictIds = resolvedConflictIds.intersect(synchronizedIds)
            historyRepository.updateSyncState(conflictingIds, SyncState.CONFLICT)
            if (invalidFiles == 0) {
                metadataStore.restored(System.currentTimeMillis())
            } else {
                metadataStore.restored(System.currentTimeMillis())
                metadataStore.failure(
                    "restore_cloud_data_invalid",
                    "不正な月別JSONを除外して、正常な月だけ復元しました",
                )
            }
            onHistoryChanged()
            val counts = historyRepository.counts()
            emitDiagnostic(
                operation = operation,
                outcome = if (invalidFiles == 0) SyncOutcome.SUCCESS else SyncOutcome.PARTIAL,
                stage = "db_update",
                code = if (invalidFiles == 0) "ok" else "restore_cloud_data_invalid",
                summary = SyncSummary(
                    confirmedExistingRecords = unchanged,
                    newConflicts = conflictingIds.count { existing[it]?.syncState != SyncState.CONFLICT },
                    existingConflicts = conflictingIds.count { existing[it]?.syncState == SyncState.CONFLICT },
                    resolvedConflicts = actuallyResolvedConflictIds.size,
                    remainingUnsynced = counts.unsynced,
                    remainingConflicts = counts.conflict,
                    invalidFiles = invalidFiles,
                    conflictFieldNames = conflictFieldNames,
                ),
            )
            RestoreResult(inserted, unchanged, conflictingIds.size, actuallyResolvedConflictIds.size, invalidFiles)
        } catch (cancelled: CancellationException) {
            emitDiagnostic(operation, SyncOutcome.CANCELLED, "cancelled", "cancelled")
            throw cancelled
        } catch (failure: GraphFailure) {
            val counts = historyRepository.counts()
            val outcome = when (failure) {
                is GraphFailure.Authentication -> SyncOutcome.AUTH_REQUIRED
                is GraphFailure.RateLimited -> SyncOutcome.WAITING
                is GraphFailure.Transient, is GraphFailure.Conflict -> SyncOutcome.RETRY
                is GraphFailure.Permanent -> SyncOutcome.PERMANENT_FAILURE
            }
            emitDiagnostic(
                operation = operation,
                outcome = outcome,
                stage = failure.stage.code,
                code = failure.diagnosticCode,
                httpStatusCode = failure.httpStatusCode,
                retryAfterSeconds = (failure as? GraphFailure.RateLimited)?.retryAfterSeconds,
                transferHost = failure.safeTransferHost,
                summary = SyncSummary(
                    remainingUnsynced = counts.unsynced,
                    remainingConflicts = counts.conflict,
                ),
            )
            throw failure
        } catch (exception: Exception) {
            val counts = historyRepository.counts()
            emitDiagnostic(
                operation = operation,
                outcome = SyncOutcome.PERMANENT_FAILURE,
                stage = "db_update",
                code = "restore_unexpected",
                summary = SyncSummary(
                    remainingUnsynced = counts.unsynced,
                    remainingConflicts = counts.conflict,
                ),
            )
            throw exception
        }
    }

    private suspend fun syncMonthWithConflictRetry(
        accessToken: String,
        yearFolderId: String,
        month: CloudMonth,
        localRecords: List<PlaybackRecordEntity>,
    ): MonthSyncResult {
        repeat(MAX_CONFLICT_RETRIES) { attempt ->
            val existing = graph.listChildren(accessToken, yearFolderId)
                .firstOrNull { !it.isFolder && it.name == month.fileName }
            val remoteJson = existing?.let { graph.download(accessToken, it.id) }
            val merge = CloudHistoryMerger.merge(remoteJson, localRecords)
            if (!merge.changed) return MonthSyncResult(merge, uploaded = false)
            val expectedContent = merge.json
            try {
                UploadCommitRecovery.uploadThenVerify(
                    upload = {
                        graph.uploadSafely(
                            accessToken = accessToken,
                            parentId = yearFolderId,
                            fileName = month.fileName,
                            existing = existing,
                            content = expectedContent.toByteArray(Charsets.UTF_8),
                        )
                    },
                    verify = {
                        verifyUploadedContent(accessToken, yearFolderId, month, expectedContent)
                    },
                )
                return MonthSyncResult(merge, uploaded = true)
            } catch (conflict: GraphFailure.Conflict) {
                if (attempt == MAX_CONFLICT_RETRIES - 1) throw conflict
            }
        }
        throw GraphFailure.Conflict(GraphStage.UPLOAD_COMPLETION)
    }

    private suspend fun verifyUploadedContent(
        accessToken: String,
        yearFolderId: String,
        month: CloudMonth,
        expectedJson: String,
    ) {
        val uploaded = graph.listChildren(accessToken, yearFolderId)
            .firstOrNull { !it.isFolder && it.name == month.fileName }
            ?: throw GraphFailure.Transient(
                stage = GraphStage.UPLOAD_COMPLETION,
                diagnosticCode = "uploaded_file_not_visible",
            )
        val actualJson = graph.download(accessToken, uploaded.id)
        val same = try {
            CloudHistoryMerger.sameDocument(expectedJson, actualJson)
        } catch (exception: CorruptCloudDataException) {
            throw GraphFailure.Transient(
                cause = exception,
                stage = GraphStage.UPLOAD_COMPLETION,
                diagnosticCode = "uploaded_content_invalid",
            )
        }
        if (!same) {
            throw GraphFailure.Transient(
                stage = GraphStage.UPLOAD_COMPLETION,
                diagnosticCode = "uploaded_content_mismatch",
            )
        }
    }

    private suspend fun applyMonthResult(
        prior: SyncSummary,
        result: MonthSyncResult,
        localRecords: List<PlaybackRecordEntity>,
    ): SyncSummary {
        val stateById = localRecords.associate { it.recordId to it.syncState }
        val synchronizedIds = result.merge.synchronizedRecordIds
        historyRepository.markSynced(synchronizedIds)
        historyRepository.updateSyncState(result.merge.conflictingRecordIds, SyncState.CONFLICT)
        return SyncSummaryCalculator.addMonth(prior, result.merge, stateById, result.uploaded)
    }

    private suspend fun GraphFailure.toSyncResult(
        operation: SyncOperation,
        partialSummary: SyncSummary,
    ): SyncRunResult {
        val counts = historyRepository.counts()
        val summary = partialSummary.copy(
            remainingUnsynced = counts.unsynced,
            remainingConflicts = counts.conflict,
        )
        return when (this) {
            is GraphFailure.Authentication -> {
                metadataStore.failure("auth_required", "Microsoftアカウントへ再接続してください")
                emitDiagnostic(
                    operation,
                    SyncOutcome.AUTH_REQUIRED,
                    stage.code,
                    diagnosticCode,
                    httpStatusCode,
                    summary = summary,
                )
                SyncRunResult.AuthRequired("Microsoftアカウントへ再接続してください")
            }
            is GraphFailure.RateLimited -> {
                val retryAt = retryAfterSeconds?.let { System.currentTimeMillis() + it * 1_000L }
                metadataStore.failure("rate_limited", "Microsoft Graphの指定時刻まで待機します", retryAt)
                emitDiagnostic(
                    operation,
                    SyncOutcome.WAITING,
                    stage.code,
                    diagnosticCode,
                    httpStatusCode,
                    retryAfterSeconds,
                    summary = summary,
                )
                SyncRunResult.Retry(
                    "rate_limited",
                    "Microsoft Graphの指定時刻まで再試行を待機しています",
                    retryAfterSeconds,
                    summary,
                )
            }
            is GraphFailure.Transient, is GraphFailure.Conflict -> {
                metadataStore.failure(diagnosticCode, "同期できませんでした。再試行予定です")
                emitDiagnostic(
                    operation,
                    SyncOutcome.RETRY,
                    stage.code,
                    diagnosticCode,
                    httpStatusCode,
                    transferHost = safeTransferHost,
                    summary = summary,
                )
                SyncRunResult.Retry(
                    diagnosticCode,
                    "同期できませんでした。再試行予定です",
                    summary = summary,
                )
            }
            is GraphFailure.Permanent -> {
                metadataStore.failure(diagnosticCode, "OneDriveの設定または応答を確認してください")
                emitDiagnostic(
                    operation,
                    SyncOutcome.PERMANENT_FAILURE,
                    stage.code,
                    diagnosticCode,
                    httpStatusCode,
                    transferHost = safeTransferHost,
                    summary = summary,
                )
                SyncRunResult.PermanentFailure(
                    diagnosticCode,
                    "同期を続行できません。安全な同期診断を確認してください",
                )
            }
        }
    }

    private fun emitDiagnostic(
        operation: SyncOperation,
        outcome: SyncOutcome,
        stage: String,
        code: String,
        httpStatusCode: Int? = null,
        retryAfterSeconds: Long? = null,
        transferHost: String? = null,
        summary: SyncSummary = SyncSummary(),
    ) {
        onDiagnostic(
            SafeSyncDiagnostic(
                occurredAtUtcMs = System.currentTimeMillis(),
                operation = operation,
                outcome = outcome,
                stage = stage,
                code = code,
                httpStatusCode = httpStatusCode,
                retryAfterSeconds = retryAfterSeconds,
                transferHost = transferHost,
                uploadedFiles = summary.uploadedFiles,
                newlyUploadedRecords = summary.newlyUploadedRecords,
                confirmedExistingRecords = summary.confirmedExistingRecords,
                newConflicts = summary.newConflicts,
                existingConflicts = summary.existingConflicts,
                resolvedConflicts = summary.resolvedConflicts,
                remainingUnsynced = summary.remainingUnsynced,
                remainingConflicts = summary.remainingConflicts,
                invalidFiles = summary.invalidFiles,
                conflictFieldNames = summary.conflictFieldNames.toList(),
            ).sanitized(),
        )
    }

    private fun CloudMonth.utcRange(): Pair<Long, Long> {
        val zone = ZoneId.of("Asia/Tokyo")
        val start = LocalDate.of(year, month, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = LocalDate.of(year, month, 1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start to end
    }

    private data class MonthSyncResult(val merge: MergeResult, val uploaded: Boolean)

    companion object {
        private const val MAX_CONFLICT_RETRIES = 3
    }
}

class AccountBindingException : Exception("The current account is not approved as the sync destination")

internal object UploadCommitRecovery {
    suspend fun uploadThenVerify(
        upload: suspend () -> UploadResult,
        verify: suspend () -> Unit,
    ) {
        var requiresVerification = true
        try {
            requiresVerification = !upload().completionMetadataConfirmed
        } catch (_: GraphFailure.UploadOutcomeUnknown) {
            // The final PUT can commit before its response is lost. Verification
            // through authenticated Graph is authoritative and does not resend data.
        }
        if (requiresVerification) verify()
    }
}

internal object SyncSummaryCalculator {
    fun addMonth(
        prior: SyncSummary,
        merge: MergeResult,
        priorStateById: Map<String, String>,
        uploaded: Boolean,
    ): SyncSummary = prior.copy(
        uploadedFiles = prior.uploadedFiles + if (uploaded) 1 else 0,
        newlyUploadedRecords = prior.newlyUploadedRecords + merge.addedRecordIds.count {
            priorStateById[it] == SyncState.UNSYNCED
        },
        confirmedExistingRecords = prior.confirmedExistingRecords + merge.matchedRecordIds.count {
            priorStateById[it] == SyncState.UNSYNCED
        },
        newConflicts = prior.newConflicts + merge.conflictingRecordIds.count {
            priorStateById[it] != SyncState.CONFLICT
        },
        existingConflicts = prior.existingConflicts + merge.conflictingRecordIds.count {
            priorStateById[it] == SyncState.CONFLICT
        },
        resolvedConflicts = prior.resolvedConflicts + merge.synchronizedRecordIds.count {
            priorStateById[it] == SyncState.CONFLICT
        },
        conflictFieldNames = prior.conflictFieldNames + merge.conflictFieldNames,
    )
}
