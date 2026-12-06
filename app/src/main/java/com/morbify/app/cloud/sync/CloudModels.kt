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
    val addedRecordIds: Set<String>,
    val matchedRecordIds: Set<String>,
    val conflictingRecordIds: Set<String>,
    val conflictFieldNames: Set<String>,
)

val MergeResult.synchronizedRecordIds: Set<String>
    get() = addedRecordIds + matchedRecordIds

data class RestoreResult(
    val inserted: Int,
    val unchanged: Int,
    val conflicts: Int,
    val resolvedConflicts: Int = 0,
    val invalidFiles: Int = 0,
)

class CorruptCloudDataException(message: String, cause: Throwable? = null) : Exception(message, cause)

sealed interface SyncRunResult {
    data class Success(val summary: SyncSummary) : SyncRunResult
    data class PartialSuccess(val summary: SyncSummary, val code: String, val message: String) : SyncRunResult
    data class Retry(
        val code: String,
        val message: String,
        val retryAfterSeconds: Long? = null,
        val summary: SyncSummary = SyncSummary(),
    ) : SyncRunResult
    data class AuthRequired(val message: String) : SyncRunResult
    data class AccountBindingRequired(val message: String) : SyncRunResult
    data class PermanentFailure(val code: String, val message: String) : SyncRunResult
    data object AlreadyRunning : SyncRunResult
    data object NothingToDo : SyncRunResult
}

data class SyncSummary(
    val uploadedFiles: Int = 0,
    val newlyUploadedRecords: Int = 0,
    val confirmedExistingRecords: Int = 0,
    val newConflicts: Int = 0,
    val existingConflicts: Int = 0,
    val resolvedConflicts: Int = 0,
    val remainingUnsynced: Int = 0,
    val remainingConflicts: Int = 0,
    val invalidFiles: Int = 0,
    val conflictFieldNames: Set<String> = emptySet(),
)
