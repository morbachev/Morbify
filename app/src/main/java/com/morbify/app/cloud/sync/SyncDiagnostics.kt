package com.morbify.app.cloud.sync

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

enum class SyncOperation(val code: String) {
    MANUAL("manual_sync"),
    AUTOMATIC("automatic_sync"),
    CONFLICT_RECHECK("conflict_recheck"),
    RESTORE("restore"),
}

enum class SyncOutcome(val code: String) {
    SUCCESS("success"),
    PARTIAL("partial"),
    RETRY("retry"),
    WAITING("waiting"),
    PERMANENT_FAILURE("permanent_failure"),
    AUTH_REQUIRED("auth_required"),
    CANCELLED("cancelled"),
    ALREADY_RUNNING("already_running"),
}

data class SafeSyncDiagnostic(
    val occurredAtUtcMs: Long,
    val operation: SyncOperation,
    val outcome: SyncOutcome,
    val stage: String,
    val code: String,
    val httpStatusCode: Int? = null,
    val retryAfterSeconds: Long? = null,
    val transferHost: String? = null,
    val uploadedFiles: Int = 0,
    val newlyUploadedRecords: Int = 0,
    val confirmedExistingRecords: Int = 0,
    val newConflicts: Int = 0,
    val existingConflicts: Int = 0,
    val resolvedConflicts: Int = 0,
    val remainingUnsynced: Int = 0,
    val remainingConflicts: Int = 0,
    val invalidFiles: Int = 0,
    val conflictFieldNames: List<String> = emptyList(),
) {
    fun sanitized(): SafeSyncDiagnostic = copy(
        stage = safeCode(stage),
        code = safeCode(code),
        transferHost = transferHost?.lowercase()?.takeIf(SAFE_HOST_REGEX::matches),
        conflictFieldNames = conflictFieldNames.map(::safeFieldName).distinct().take(20),
    )

    private fun safeCode(value: String): String =
        value.lowercase().take(64).takeIf(SAFE_CODE_REGEX::matches) ?: "unknown"

    private fun safeFieldName(value: String): String =
        value.take(64).takeIf(SAFE_FIELD_REGEX::matches) ?: "custom_field"

    private companion object {
        val SAFE_CODE_REGEX = Regex("[a-z0-9_.-]+")
        val SAFE_FIELD_REGEX = Regex("[A-Za-z0-9_.-]+")
        val SAFE_HOST_REGEX = Regex("[a-z0-9.-]+")
    }
}

class SyncDiagnosticStore(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun get(): SafeSyncDiagnostic? {
        val raw = preferences.getString(KEY_DIAGNOSTIC, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            SafeSyncDiagnostic(
                occurredAtUtcMs = json.getLong("occurred_at_utc_ms"),
                operation = SyncOperation.entries.first { it.code == json.getString("operation") },
                outcome = SyncOutcome.entries.first { it.code == json.getString("outcome") },
                stage = json.getString("stage"),
                code = json.getString("code"),
                httpStatusCode = json.optInt("http_status", -1).takeIf { it >= 0 },
                retryAfterSeconds = json.optLong("retry_after_seconds", -1L).takeIf { it >= 0L },
                transferHost = json.optString("transfer_host").takeIf(String::isNotBlank),
                uploadedFiles = json.optInt("uploaded_files"),
                newlyUploadedRecords = json.optInt("newly_uploaded_records"),
                confirmedExistingRecords = json.optInt("confirmed_existing_records"),
                newConflicts = json.optInt("new_conflicts"),
                existingConflicts = json.optInt("existing_conflicts"),
                resolvedConflicts = json.optInt("resolved_conflicts"),
                remainingUnsynced = json.optInt("remaining_unsynced"),
                remainingConflicts = json.optInt("remaining_conflicts"),
                invalidFiles = json.optInt("invalid_files"),
                conflictFieldNames = json.optJSONArray("conflict_fields")?.let { array ->
                    (0 until array.length()).map(array::getString)
                }.orEmpty(),
            ).sanitized()
        }.getOrNull()
    }

    fun set(value: SafeSyncDiagnostic) {
        val safe = value.sanitized()
        val json = JSONObject()
            .put("occurred_at_utc_ms", safe.occurredAtUtcMs)
            .put("operation", safe.operation.code)
            .put("outcome", safe.outcome.code)
            .put("stage", safe.stage)
            .put("code", safe.code)
            .put("http_status", safe.httpStatusCode ?: JSONObject.NULL)
            .put("retry_after_seconds", safe.retryAfterSeconds ?: JSONObject.NULL)
            .put("transfer_host", safe.transferHost ?: JSONObject.NULL)
            .put("uploaded_files", safe.uploadedFiles)
            .put("newly_uploaded_records", safe.newlyUploadedRecords)
            .put("confirmed_existing_records", safe.confirmedExistingRecords)
            .put("new_conflicts", safe.newConflicts)
            .put("existing_conflicts", safe.existingConflicts)
            .put("resolved_conflicts", safe.resolvedConflicts)
            .put("remaining_unsynced", safe.remainingUnsynced)
            .put("remaining_conflicts", safe.remainingConflicts)
            .put("invalid_files", safe.invalidFiles)
            .put("conflict_fields", JSONArray(safe.conflictFieldNames))
        preferences.edit { putString(KEY_DIAGNOSTIC, json.toString()) }
    }

    companion object {
        private const val FILE_NAME = "morbify_sync_diagnostic"
        private const val KEY_DIAGNOSTIC = "last_safe_sync_diagnostic"
    }
}

fun buildSafeSyncReport(value: SafeSyncDiagnostic?): String = buildString {
    appendLine("Morbify safe sync diagnostic")
    appendLine("contains_secrets=false")
    if (value == null) {
        appendLine("result=not_run")
        return@buildString
    }
    val safe = value.sanitized()
    appendLine("occurred_at_utc_ms=${safe.occurredAtUtcMs}")
    appendLine("operation=${safe.operation.code}")
    appendLine("outcome=${safe.outcome.code}")
    appendLine("stage=${safe.stage}")
    appendLine("code=${safe.code}")
    safe.httpStatusCode?.let { appendLine("http_status=$it") }
    safe.retryAfterSeconds?.let { appendLine("retry_after_seconds=$it") }
    safe.transferHost?.let { appendLine("transfer_host=$it") }
    appendLine("uploaded_files=${safe.uploadedFiles}")
    appendLine("newly_uploaded_records=${safe.newlyUploadedRecords}")
    appendLine("confirmed_existing_records=${safe.confirmedExistingRecords}")
    appendLine("new_conflicts=${safe.newConflicts}")
    appendLine("existing_conflicts=${safe.existingConflicts}")
    appendLine("resolved_conflicts=${safe.resolvedConflicts}")
    appendLine("remaining_unsynced=${safe.remainingUnsynced}")
    appendLine("remaining_conflicts=${safe.remainingConflicts}")
    appendLine("invalid_files=${safe.invalidFiles}")
    appendLine("conflict_fields=${safe.conflictFieldNames.joinToString(",")}")
    appendLine("excluded=token,url_query,email,account_id,record_id,track_data,response_body,exception_message")
}
