package com.morbify.app.cloud.sync

import com.morbify.app.cloud.auth.AuthRequiredException
import com.morbify.app.cloud.auth.CloudPreferences
import com.morbify.app.cloud.auth.MicrosoftAuthManager
import com.morbify.app.cloud.graph.GraphFailure
import com.morbify.app.cloud.graph.GraphResponseTooLargeException
import com.morbify.app.cloud.graph.OneDriveGraphClient
import com.morbify.app.history.data.PlaybackHistoryRepository
import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.domain.SyncState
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
) {
    private val mutex = Mutex()

    suspend fun sync(verifyAllLocalMonths: Boolean): SyncRunResult = mutex.withLock {
        val now = System.currentTimeMillis()
        val metadata = metadataStore.get()
        metadata.retryNotBeforeUtcMs?.takeIf { it > now }?.let { retryAt ->
            return SyncRunResult.Retry(
                code = "retry_after",
                message = "Microsoft Graphの再試行待機中です",
                retryAfterSeconds = ((retryAt - now) / 1_000L).coerceAtLeast(1L),
            )
        }
        val pending = historyRepository.pendingSyncRecords()
        if (pending.isEmpty() && !verifyAllLocalMonths) return SyncRunResult.NothingToDo
        val allRecords = if (verifyAllLocalMonths) historyRepository.allFinalized() else null
        val months = (allRecords ?: pending).map(CloudMonth::from).toSortedSet()
        if (months.isEmpty()) return SyncRunResult.NothingToDo
        metadataStore.attempt(now)

        val session = try {
            authManager.acquireTokenSilently()
        } catch (_: AuthRequiredException) {
            metadataStore.failure("auth_required", "Microsoftアカウントへ再接続してください")
            return SyncRunResult.AuthRequired("Microsoftアカウントへ再接続してください")
        } catch (_: Exception) {
            metadataStore.failure("auth_error", "Microsoft認証を確認できませんでした")
            return SyncRunResult.AuthRequired("Microsoft認証を確認できませんでした")
        }
        if (preferences.ownerHash() != session.accountOwnerHash) {
            metadataStore.failure("account_binding_required", "同期先アカウントの確認が必要です")
            return SyncRunResult.AccountBindingRequired("同期先アカウントの確認が必要です")
        }

        return try {
            val root = graph.appRoot(session.accessToken)
            val yearFolders = mutableMapOf<String, String>()
            var uploadedFiles = 0
            var synchronizedRecords = 0
            var conflicts = 0
            months.forEach { month ->
                val range = month.utcRange()
                val monthRecords = historyRepository.finalizedInRange(range.first, range.second)
                if (monthRecords.isEmpty()) return@forEach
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
                if (result.uploaded) uploadedFiles += 1
                historyRepository.markSynced(result.merge.synchronizedRecordIds)
                historyRepository.updateSyncState(result.merge.conflictingRecordIds, SyncState.CONFLICT)
                synchronizedRecords += result.merge.synchronizedRecordIds.size
                conflicts += result.merge.conflictingRecordIds.size
            }
            metadataStore.success(System.currentTimeMillis())
            onHistoryChanged()
            SyncRunResult.Success(uploadedFiles, synchronizedRecords, conflicts)
        } catch (failure: GraphFailure) {
            failure.toSyncResult()
        } catch (_: CorruptCloudDataException) {
            metadataStore.failure("cloud_data_invalid", "OneDrive上の履歴JSONが不正なため上書きしませんでした")
            SyncRunResult.PermanentFailure(
                "cloud_data_invalid",
                "OneDrive上の履歴JSONが不正なため上書きしませんでした",
            )
        } catch (_: GraphResponseTooLargeException) {
            metadataStore.failure("cloud_file_too_large", "月別JSONが安全上限を超えています")
            SyncRunResult.PermanentFailure("cloud_file_too_large", "月別JSONが安全上限を超えています")
        } catch (_: Exception) {
            metadataStore.failure("sync_unexpected", "同期中に予期しないエラーが発生しました")
            SyncRunResult.Retry("sync_unexpected", "同期中に予期しないエラーが発生しました")
        }
    }

    suspend fun restore(): RestoreResult = mutex.withLock {
        val now = System.currentTimeMillis()
        metadataStore.attempt(now)
        val session = authManager.acquireTokenSilently()
        if (preferences.ownerHash() != session.accountOwnerHash) {
            throw AccountBindingException()
        }
        val root = graph.appRoot(session.accessToken)
        val remoteById = linkedMapOf<String, PlaybackRecordEntity>()
        graph.listChildren(session.accessToken, root.id)
            .filter { it.isFolder && it.name.matches(Regex("\\d{4}")) }
            .sortedBy { it.name }
            .forEach { yearFolder ->
                graph.listChildren(session.accessToken, yearFolder.id)
                    .filter { !it.isFolder && CloudMonth.parse(yearFolder.name, it.name) != null }
                    .sortedBy { it.name }
                    .forEach { file ->
                        val records = CloudHistoryMerger.parseForRestore(
                            graph.download(session.accessToken, file.id),
                        )
                        records.forEach { record ->
                            val prior = remoteById.putIfAbsent(record.recordId, record)
                            if (prior != null && !CloudHistoryMerger.sameRecord(prior, record)) {
                                throw CorruptCloudDataException("UUID differs between cloud files")
                            }
                        }
                    }
            }
        val existing = historyRepository.recordsByIds(remoteById.keys)
        val newRecords = mutableListOf<PlaybackRecordEntity>()
        val conflictingIds = mutableSetOf<String>()
        var unchanged = 0
        remoteById.forEach { (id, remote) ->
            val local = existing[id]
            when {
                local == null -> newRecords += remote
                CloudHistoryMerger.sameRecord(local, remote) -> unchanged += 1
                else -> conflictingIds += id
            }
        }
        val inserted = historyRepository.insertRestored(newRecords)
        historyRepository.updateSyncState(conflictingIds, SyncState.CONFLICT)
        metadataStore.restored(System.currentTimeMillis())
        onHistoryChanged()
        RestoreResult(inserted, unchanged, conflictingIds.size)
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
            try {
                graph.uploadSafely(
                    accessToken = accessToken,
                    parentId = yearFolderId,
                    fileName = month.fileName,
                    existing = existing,
                    content = merge.json.toByteArray(Charsets.UTF_8),
                )
                return MonthSyncResult(merge, uploaded = true)
            } catch (conflict: GraphFailure.Conflict) {
                if (attempt == MAX_CONFLICT_RETRIES - 1) throw conflict
            }
        }
        throw GraphFailure.Conflict()
    }

    private suspend fun GraphFailure.toSyncResult(): SyncRunResult = when (this) {
        is GraphFailure.Authentication -> {
            metadataStore.failure("auth_required", "Microsoftアカウントへ再接続してください")
            SyncRunResult.AuthRequired("Microsoftアカウントへ再接続してください")
        }
        is GraphFailure.RateLimited -> {
            val retryAt = retryAfterSeconds?.let { System.currentTimeMillis() + it * 1_000L }
            metadataStore.failure("rate_limited", "Microsoft Graphの制限により再試行します", retryAt)
            SyncRunResult.Retry("rate_limited", "Microsoft Graphの制限により再試行します", retryAfterSeconds)
        }
        is GraphFailure.Transient, is GraphFailure.Conflict -> {
            val code = if (this is GraphFailure.Conflict) "cloud_conflict" else "network_or_server"
            metadataStore.failure(code, "同期を安全に完了できなかったため再試行します")
            SyncRunResult.Retry(code, "同期を安全に完了できなかったため再試行します")
        }
        is GraphFailure.Permanent -> {
            metadataStore.failure("graph_http_$statusCode", "Microsoft Graph要求に失敗しました")
            SyncRunResult.PermanentFailure("graph_http_$statusCode", "Microsoft Graph要求に失敗しました")
        }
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
