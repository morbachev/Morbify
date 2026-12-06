package com.morbify.app.cloud.auth

import com.microsoft.identity.client.exception.MsalException
import com.morbify.app.cloud.graph.GraphFailure
import java.time.Instant

enum class AuthenticationStage(val code: String, val label: String) {
    CONFIG_VALIDATION("CONFIG_VALIDATION", "APK署名・リダイレクト設定の確認"),
    CONFIG_GENERATION("CONFIG_GENERATION", "MSAL設定の生成"),
    MSAL_INITIALIZATION("MSAL_INITIALIZATION", "MSAL初期化"),
    ACCOUNT_LOOKUP("ACCOUNT_LOOKUP", "保存済みアカウントの確認"),
    INTERACTIVE_AUTH("INTERACTIVE_AUTH", "対話型認証"),
    ACCOUNT_CONFIRMATION("ACCOUNT_CONFIRMATION", "認証アカウントの確認"),
    SILENT_TOKEN("SILENT_TOKEN", "トークン取得"),
    GRAPH_CONNECTIVITY("GRAPH_CONNECTIVITY", "Microsoft Graph接続"),
}

enum class AuthenticationResult {
    SUCCESS,
    FAILURE,
    CANCELLED,
}

data class SafeAuthDiagnostic(
    val occurredAtUtcMs: Long,
    val result: AuthenticationResult,
    val stage: AuthenticationStage,
    val errorCode: String,
    val exceptionType: String? = null,
    val msalErrorCode: String? = null,
    val aadstsCode: String? = null,
    val httpStatusCode: Int? = null,
)

data class AuthConfigurationSnapshot(
    val packageName: String,
    val actualSignatureHash: String?,
    val expectedSignatureHash: String,
    val manifestRedirectHandledByMsal: Boolean,
    val clientIdConfigured: Boolean,
) {
    val signatureMatches: Boolean
        get() = actualSignatureHash == expectedSignatureHash
}

class AuthenticationStageException(
    val stage: AuthenticationStage,
    cause: Throwable,
) : Exception("Authentication failed at ${stage.code}", cause)

class AuthenticationConfigurationException(val diagnosticCode: String) : Exception(diagnosticCode)

fun Throwable.toSafeAuthDiagnostic(
    fallbackStage: AuthenticationStage,
    nowUtcMs: Long = System.currentTimeMillis(),
): SafeAuthDiagnostic {
    val staged = causeChain().filterIsInstance<AuthenticationStageException>().firstOrNull()
    val stage = staged?.stage ?: fallbackStage
    val causes = causeChain().toList()
    val configuration = causes.filterIsInstance<AuthenticationConfigurationException>().firstOrNull()
    val msal = causes.filterIsInstance<MsalException>().firstOrNull()
    val graph = causes.filterIsInstance<GraphFailure>().firstOrNull()
    val cancelled = causes.any { it is AuthCancelledException }
    val aadsts = causes.asSequence()
        .mapNotNull(Throwable::message)
        .mapNotNull { AADSTS_PATTERN.find(it)?.value }
        .firstOrNull()
    val httpStatus = when (graph) {
        is GraphFailure.Authentication -> graph.statusCode
        is GraphFailure.Permanent -> graph.statusCode.takeIf { it > 0 }
        else -> null
    }
    val code = when {
        cancelled -> "USER_CANCELLED"
        configuration != null -> configuration.diagnosticCode
        graph is GraphFailure.Authentication -> "GRAPH_AUTH_${graph.statusCode}"
        graph is GraphFailure.RateLimited -> "GRAPH_RATE_LIMITED"
        graph is GraphFailure.Transient -> "GRAPH_NETWORK_OR_SERVER"
        graph is GraphFailure.Conflict -> "GRAPH_CONFLICT"
        graph is GraphFailure.Permanent -> if (graph.statusCode > 0) {
            "GRAPH_HTTP_${graph.statusCode}"
        } else {
            graph.diagnosticCode.uppercase()
        }
        msal != null -> safeCode(msal.errorCode) ?: "MSAL_ERROR"
        causes.any { it is AuthRequiredException } -> "AUTH_REQUIRED"
        else -> "UNEXPECTED_${safeCode(causes.lastOrNull()?.javaClass?.simpleName) ?: "ERROR"}"
    }
    val diagnosticCause = causes.firstOrNull {
        it !is AuthenticationStageException && it !is AuthRequiredException
    }
    return SafeAuthDiagnostic(
        occurredAtUtcMs = nowUtcMs,
        result = if (cancelled) AuthenticationResult.CANCELLED else AuthenticationResult.FAILURE,
        stage = stage,
        errorCode = safeCode(code) ?: "UNKNOWN_ERROR",
        exceptionType = safeCode(diagnosticCause?.javaClass?.simpleName),
        msalErrorCode = safeCode(msal?.errorCode),
        aadstsCode = safeCode(aadsts),
        httpStatusCode = httpStatus,
    )
}

fun buildSafeAuthenticationReport(
    diagnostic: SafeAuthDiagnostic?,
    configuration: AuthConfigurationSnapshot,
): String = buildString {
    appendLine("Morbify Microsoft authentication diagnostic v1")
    appendLine("generated_at_utc=${Instant.now()}")
    appendLine("diagnostic_contains_tokens=false")
    appendLine("diagnostic_contains_account_information=false")
    appendLine("client_id_included=false")
    appendLine("package_name=${configuration.packageName}")
    appendLine("actual_signature_hash=${configuration.actualSignatureHash ?: "UNAVAILABLE"}")
    appendLine("expected_signature_hash=${configuration.expectedSignatureHash}")
    appendLine("signature_hash_match=${configuration.signatureMatches}")
    appendLine("manifest_redirect_uri=${MicrosoftAuthManager.MANIFEST_REDIRECT_URI}")
    appendLine("manifest_redirect_encoding=RAW_BASE64")
    appendLine("manifest_redirect_handler_ok=${configuration.manifestRedirectHandledByMsal}")
    appendLine("msal_redirect_uri=${MicrosoftAuthManager.MSAL_REDIRECT_URI}")
    appendLine("msal_redirect_encoding=URL_ENCODED")
    appendLine("client_id_configured=${configuration.clientIdConfigured}")
    appendLine("client_id_source=USER_SETTINGS_DYNAMIC_JSON")
    appendLine("authority_audience=${MicrosoftAuthManager.AUTHORITY_AUDIENCE}")
    appendLine("authority_endpoint=https://login.microsoftonline.com/consumers")
    appendLine("account_mode=${MicrosoftAuthManager.ACCOUNT_MODE}")
    appendLine("msal_initialization=createSingleAccountPublicClientApplication")
    appendLine("browser_tab_activity=com.microsoft.identity.client.BrowserTabActivity")
    appendLine("broker_redirect_uri_registered=false")
    appendLine("graph_scope=${MicrosoftAuthManager.SCOPES.single()}")
    appendLine("graph_endpoint=/me/drive/special/approot")
    if (diagnostic == null) {
        appendLine("last_result=NOT_RUN")
    } else {
        appendLine("last_result=${diagnostic.result.name}")
        appendLine("last_occurred_at_utc=${Instant.ofEpochMilli(diagnostic.occurredAtUtcMs)}")
        appendLine("last_stage=${diagnostic.stage.code}")
        appendLine("last_stage_label=${diagnostic.stage.label}")
        appendLine("error_code=${diagnostic.errorCode}")
        diagnostic.exceptionType?.let { appendLine("exception_type=$it") }
        diagnostic.msalErrorCode?.let { appendLine("msal_error_code=$it") }
        diagnostic.aadstsCode?.let { appendLine("aadsts_code=$it") }
        diagnostic.httpStatusCode?.let { appendLine("http_status=$it") }
    }
}

private fun Throwable.causeChain(): Sequence<Throwable> = sequence {
    val seen = mutableSetOf<Throwable>()
    var current: Throwable? = this@causeChain
    while (current != null && seen.add(current)) {
        yield(current)
        current = current.cause
    }
}

private fun safeCode(value: String?): String? = value
    ?.take(96)
    ?.filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
    ?.takeIf(String::isNotBlank)

private val AADSTS_PATTERN = Regex("AADSTS\\d{4,8}", RegexOption.IGNORE_CASE)
