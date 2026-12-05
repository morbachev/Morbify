package com.morbify.app.cloud.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

data class CloudSettings(
    val clientId: String,
    val automaticSync: Boolean,
    val wifiOnly: Boolean,
    val chargingOnly: Boolean,
)

class CloudPreferences(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun settings(): CloudSettings = CloudSettings(
        clientId = preferences.getString(KEY_CLIENT_ID, "").orEmpty(),
        automaticSync = preferences.getBoolean(KEY_AUTOMATIC_SYNC, true),
        wifiOnly = preferences.getBoolean(KEY_WIFI_ONLY, false),
        chargingOnly = preferences.getBoolean(KEY_CHARGING_ONLY, false),
    )

    fun saveSettings(value: CloudSettings) {
        preferences.edit {
            putString(KEY_CLIENT_ID, value.clientId.trim())
            putBoolean(KEY_AUTOMATIC_SYNC, value.automaticSync)
            putBoolean(KEY_WIFI_ONLY, value.wifiOnly)
            putBoolean(KEY_CHARGING_ONLY, value.chargingOnly)
        }
    }

    fun ownerHash(): String? = preferences.getString(KEY_OWNER_HASH, null)

    fun setOwnerHash(value: String?) {
        preferences.edit {
            if (value == null) remove(KEY_OWNER_HASH) else putString(KEY_OWNER_HASH, value)
        }
    }

    fun authDiagnostic(): SafeAuthDiagnostic? {
        val stage = preferences.getString(KEY_AUTH_STAGE, null)
            ?.let { value -> AuthenticationStage.entries.firstOrNull { it.code == value } }
            ?: return null
        val result = preferences.getString(KEY_AUTH_RESULT, null)
            ?.let { value -> AuthenticationResult.entries.firstOrNull { it.name == value } }
            ?: return null
        return SafeAuthDiagnostic(
            occurredAtUtcMs = preferences.getLong(KEY_AUTH_TIME, 0L),
            result = result,
            stage = stage,
            errorCode = preferences.getString(KEY_AUTH_ERROR_CODE, "UNKNOWN_ERROR").orEmpty(),
            exceptionType = preferences.getString(KEY_AUTH_EXCEPTION_TYPE, null),
            msalErrorCode = preferences.getString(KEY_AUTH_MSAL_CODE, null),
            aadstsCode = preferences.getString(KEY_AUTH_AADSTS_CODE, null),
            httpStatusCode = preferences.getInt(KEY_AUTH_HTTP_STATUS, 0).takeIf { it > 0 },
        )
    }

    fun setAuthDiagnostic(value: SafeAuthDiagnostic) {
        preferences.edit {
            putLong(KEY_AUTH_TIME, value.occurredAtUtcMs)
            putString(KEY_AUTH_RESULT, value.result.name)
            putString(KEY_AUTH_STAGE, value.stage.code)
            putString(KEY_AUTH_ERROR_CODE, value.errorCode)
            putNullableString(KEY_AUTH_EXCEPTION_TYPE, value.exceptionType)
            putNullableString(KEY_AUTH_MSAL_CODE, value.msalErrorCode)
            putNullableString(KEY_AUTH_AADSTS_CODE, value.aadstsCode)
            if (value.httpStatusCode == null) remove(KEY_AUTH_HTTP_STATUS)
            else putInt(KEY_AUTH_HTTP_STATUS, value.httpStatusCode)
        }
    }

    companion object {
        private const val FILE_NAME = "morbify_cloud_settings"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_AUTOMATIC_SYNC = "automatic_sync"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHARGING_ONLY = "charging_only"
        private const val KEY_OWNER_HASH = "owner_hash_sha256"
        private const val KEY_AUTH_TIME = "auth_diagnostic_time"
        private const val KEY_AUTH_RESULT = "auth_diagnostic_result"
        private const val KEY_AUTH_STAGE = "auth_diagnostic_stage"
        private const val KEY_AUTH_ERROR_CODE = "auth_diagnostic_error_code"
        private const val KEY_AUTH_EXCEPTION_TYPE = "auth_diagnostic_exception_type"
        private const val KEY_AUTH_MSAL_CODE = "auth_diagnostic_msal_code"
        private const val KEY_AUTH_AADSTS_CODE = "auth_diagnostic_aadsts_code"
        private const val KEY_AUTH_HTTP_STATUS = "auth_diagnostic_http_status"

        fun isValidClientId(value: String): Boolean = runCatching {
            java.util.UUID.fromString(value.trim())
        }.isSuccess
    }
}

private fun SharedPreferences.Editor.putNullableString(
    key: String,
    value: String?,
) {
    if (value == null) remove(key) else putString(key, value)
}
