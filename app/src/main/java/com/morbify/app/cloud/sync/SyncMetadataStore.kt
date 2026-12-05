package com.morbify.app.cloud.sync

import com.morbify.app.history.data.SyncMetadataDao
import com.morbify.app.history.data.SyncMetadataEntity

class SyncMetadataStore(private val dao: SyncMetadataDao) {
    suspend fun get(): SyncMetadataEntity = dao.get() ?: SyncMetadataEntity()

    suspend fun attempt(now: Long) {
        dao.upsert(get().copy(lastAttemptAtUtcMs = now, lastErrorCode = null, lastErrorMessage = null))
    }

    suspend fun success(now: Long) {
        dao.upsert(
            get().copy(
                lastAttemptAtUtcMs = now,
                lastSuccessAtUtcMs = now,
                lastErrorCode = null,
                lastErrorMessage = null,
                retryNotBeforeUtcMs = null,
            ),
        )
    }

    suspend fun restored(now: Long) {
        dao.upsert(
            get().copy(
                lastAttemptAtUtcMs = now,
                lastRestoreAtUtcMs = now,
                lastErrorCode = null,
                lastErrorMessage = null,
                retryNotBeforeUtcMs = null,
            ),
        )
    }

    suspend fun failure(code: String, message: String, retryNotBeforeUtcMs: Long? = null) {
        dao.upsert(
            get().copy(
                lastErrorCode = code.take(64),
                lastErrorMessage = message.take(256),
                retryNotBeforeUtcMs = retryNotBeforeUtcMs,
            ),
        )
    }
}
