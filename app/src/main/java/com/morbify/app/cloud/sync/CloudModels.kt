package com.morbify.app.cloud.sync

import com.morbify.app.history.data.PlaybackRecordEntity
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

data class CloudMonth(val year: Int, val month: Int) : Comparable<CloudMonth> {
    val yearFolder: String get() = year.toString()
    val fileName: String get() = "%04d-%02d.json".format(year, month)

    override fun compareTo(other: CloudMonth): Int = compareValuesBy(this, other, CloudMonth::year, CloudMonth::month)

    companion object {
        private val TOKYO = ZoneId.of("Asia/Tokyo")

        fun from(record: PlaybackRecordEntity): CloudMonth {
            val effectiveMs = record.endedAtUtcMs ?: record.lastObservedAtUtcMs
            val yearMonth = YearMonth.from(Instant.ofEpochMilli(effectiveMs).atZone(TOKYO))
            return CloudMonth(yearMonth.year, yearMonth.monthValue)
        }

        fun parse(yearFolder: String, fileName: String): CloudMonth? {
            val year = yearFolder.toIntOrNull() ?: return null
            val match = Regex("^(\\d{4})-(\\d{2})\\.json$").matchEntire(fileName) ?: return null
            if (match.groupValues[1].toInt() != year) return null
            val month = match.groupValues[2].toInt()
            if (month !in 1..12) return null
            return CloudMonth(year, month)
        }
    }
}

data class MergeResult(
    val json: String,
    val changed: Boolean,
    val synchronizedRecordIds: Set<String>,
    val conflictingRecordIds: Set<String>,
)

data class RestoreResult(
    val inserted: Int,
    val unchanged: Int,
    val conflicts: Int,
)

class CorruptCloudDataException(message: String, cause: Throwable? = null) : Exception(message, cause)

sealed interface SyncRunResult {
    data class Success(val uploadedFiles: Int, val synchronizedRecords: Int, val conflicts: Int) : SyncRunResult
    data class Retry(val code: String, val message: String, val retryAfterSeconds: Long? = null) : SyncRunResult
    data class AuthRequired(val message: String) : SyncRunResult
    data class AccountBindingRequired(val message: String) : SyncRunResult
    data class PermanentFailure(val code: String, val message: String) : SyncRunResult
    data object NothingToDo : SyncRunResult
}
