package com.morbify.app.history.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "last_attempt_at_utc_ms")
    val lastAttemptAtUtcMs: Long? = null,
    @ColumnInfo(name = "last_success_at_utc_ms")
    val lastSuccessAtUtcMs: Long? = null,
    @ColumnInfo(name = "last_restore_at_utc_ms")
    val lastRestoreAtUtcMs: Long? = null,
    @ColumnInfo(name = "last_error_code")
    val lastErrorCode: String? = null,
    @ColumnInfo(name = "last_error_message")
    val lastErrorMessage: String? = null,
    @ColumnInfo(name = "retry_not_before_utc_ms")
    val retryNotBeforeUtcMs: Long? = null,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
