package com.morbify.app.cloud.graph

import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class DriveItem(
    val id: String,
    val name: String,
    val eTag: String?,
    val isFolder: Boolean,
)

enum class GraphStage(val code: String) {
    UNKNOWN("unknown"),
    APP_ROOT("approot"),
    LIST_CHILDREN("list_children"),
    CREATE_FOLDER("create_folder"),
    DOWNLOAD("download"),
    CREATE_UPLOAD_SESSION("session_create"),
    UPLOAD_CHUNK("chunk_send"),
    UPLOAD_COMPLETION("completion"),
}

sealed class GraphFailure(
    message: String,
    cause: Throwable? = null,
    open val stage: GraphStage = GraphStage.UNKNOWN,
    open val diagnosticCode: String,
    open val httpStatusCode: Int? = null,
    open val safeTransferHost: String? = null,
) : Exception(message, cause) {
    class Authentication(
        val statusCode: Int,
        override val stage: GraphStage = GraphStage.UNKNOWN,
    ) : GraphFailure(
        "Microsoft authentication is required",
        stage = stage,
        diagnosticCode = "graph_auth_$statusCode",
        httpStatusCode = statusCode,
    )

    class Conflict(
        override val stage: GraphStage = GraphStage.UNKNOWN,
        statusCode: Int = 409,
    ) : GraphFailure(
        "OneDrive item changed concurrently",
        stage = stage,
        diagnosticCode = "graph_conflict_$statusCode",
        httpStatusCode = statusCode,
    )

    class RateLimited(
        val retryAfterSeconds: Long?,
        override val stage: GraphStage = GraphStage.UNKNOWN,
    ) : GraphFailure(
        "Microsoft Graph rate limit",
        stage = stage,
        diagnosticCode = "graph_rate_limited",
        httpStatusCode = 429,
    )

    open class Transient(
        cause: Throwable? = null,
        override val stage: GraphStage = GraphStage.UNKNOWN,
        override val diagnosticCode: String = "network_or_server",
        override val httpStatusCode: Int? = null,
    ) : GraphFailure(
        "Temporary Microsoft Graph failure",
        cause,
        stage,
        diagnosticCode,
        httpStatusCode,
    )

    class UploadOutcomeUnknown(
        cause: Throwable,
    ) : Transient(
        cause = cause,
        stage = GraphStage.UPLOAD_COMPLETION,
        diagnosticCode = "upload_outcome_unknown",
    )

    open class Permanent(
        val statusCode: Int,
        message: String,
        override val stage: GraphStage = GraphStage.UNKNOWN,
        override val diagnosticCode: String = "graph_http_$statusCode",
        override val safeTransferHost: String? = null,
    ) : GraphFailure(
        message,
        stage = stage,
        diagnosticCode = diagnosticCode,
        httpStatusCode = statusCode.takeIf { it > 0 },
        safeTransferHost = safeTransferHost,
    )

    class TransferOriginRejected(
        override val stage: GraphStage,
        override val safeTransferHost: String?,
    ) : Permanent(
        statusCode = 0,
        message = "Unrecognized Microsoft file-transfer origin",
        stage = stage,
        diagnosticCode = "transfer_origin_rejected",
        safeTransferHost = safeTransferHost,
    )
}

data class UploadResult(val completionMetadataConfirmed: Boolean)

class OneDriveGraphClient(private val http: GraphHttpClient = GraphHttpClient()) {
    suspend fun appRoot(accessToken: String): DriveItem = requestJson(
        "GET",
        "$GRAPH_BASE/me/drive/special/approot",
        accessToken = accessToken,
        stage = GraphStage.APP_ROOT,
    ).toDriveItem(GraphStage.APP_ROOT)

    suspend fun listChildren(accessToken: String, parentId: String): List<DriveItem> {
        val items = mutableListOf<DriveItem>()
        var nextUrl: String? = "$GRAPH_BASE/me/drive/items/${segment(parentId)}/children?%24select=id,name,eTag,folder,file&%24top=200"
        while (nextUrl != null) {
            try {
                CloudUrlPolicy.requireGraphApi(nextUrl)
            } catch (exception: IllegalArgumentException) {
                throw GraphFailure.Permanent(
                    0,
                    "Invalid Graph pagination origin",
                    GraphStage.LIST_CHILDREN,
                    "graph_pagination_origin_rejected",
                )
            }
            val response = requestJson(
                "GET",
                nextUrl,
                accessToken = accessToken,
                stage = GraphStage.LIST_CHILDREN,
            )
            val values = runCatching { response.getJSONArray("value") }.getOrElse {
                throw GraphFailure.Transient(it, GraphStage.LIST_CHILDREN, "list_response_invalid")
            }
            repeat(values.length()) { index ->
                items += values.getJSONObject(index).toDriveItem(GraphStage.LIST_CHILDREN)
            }
            nextUrl = response.optString("@odata.nextLink").takeIf(String::isNotBlank)
        }
        return items
    }

    suspend fun ensureYearFolder(accessToken: String, rootId: String, year: String): DriveItem {
        listChildren(accessToken, rootId).firstOrNull { it.name == year && it.isFolder }?.let { return it }
        val body = JSONObject()
            .put("name", year)
            .put("folder", JSONObject())
            .put("@microsoft.graph.conflictBehavior", "fail")
            .toString()
            .toByteArray(Charsets.UTF_8)
        return try {
            requestJson(
                method = "POST",
                url = "$GRAPH_BASE/me/drive/items/${segment(rootId)}/children",
                accessToken = accessToken,
                body = body,
                stage = GraphStage.CREATE_FOLDER,
            ).toDriveItem(GraphStage.CREATE_FOLDER)
        } catch (_: GraphFailure.Conflict) {
            listChildren(accessToken, rootId).firstOrNull { it.name == year && it.isFolder }
                ?: throw GraphFailure.Transient(
                    stage = GraphStage.CREATE_FOLDER,
                    diagnosticCode = "folder_conflict_not_visible",
                )
        }
    }

    suspend fun download(accessToken: String, itemId: String): String {
        val first = requestRaw(
            method = "GET",
            url = "$GRAPH_BASE/me/drive/items/${segment(itemId)}/content",
            accessToken = accessToken,
            maximumResponseBytes = MAX_HISTORY_BYTES,
            allowRedirect = true,
            stage = GraphStage.DOWNLOAD,
        )
        val response = if (first.code in REDIRECT_CODES) {
            val location = first.header("Location") ?: throw GraphFailure.Transient(
                stage = GraphStage.DOWNLOAD,
                diagnosticCode = "download_redirect_missing",
                httpStatusCode = first.code,
            )
            validateTransferOrigin(location, GraphStage.DOWNLOAD)
            requestRaw(
                method = "GET",
                url = location,
                accessToken = null,
                maximumResponseBytes = MAX_HISTORY_BYTES,
                stage = GraphStage.DOWNLOAD,
            )
        } else {
            first
        }
        ensureSuccess(response, GraphStage.DOWNLOAD)
        return response.body.toString(Charsets.UTF_8)
    }

    suspend fun uploadSafely(
        accessToken: String,
        parentId: String,
        fileName: String,
        existing: DriveItem?,
        content: ByteArray,
    ): UploadResult {
        if (content.isEmpty()) {
            throw GraphFailure.Permanent(0, "Empty upload", GraphStage.CREATE_UPLOAD_SESSION, "upload_empty")
        }
        if (content.size > MAX_HISTORY_BYTES) throw GraphResponseTooLargeException()
        val sessionUrl = if (existing == null) {
            "$GRAPH_BASE/me/drive/items/${segment(parentId)}:/${segment(fileName)}:/createUploadSession"
        } else {
            "$GRAPH_BASE/me/drive/items/${segment(existing.id)}/createUploadSession"
        }
        val conflictBehavior = if (existing == null) "fail" else "replace"
        val body = JSONObject()
            .put(
                "item",
                JSONObject()
                    .put("@microsoft.graph.conflictBehavior", conflictBehavior)
                    .put("name", fileName),
            )
            .toString()
            .toByteArray(Charsets.UTF_8)
        val headers = existing?.eTag?.let { mapOf("If-Match" to it) }.orEmpty()
        val session = requestJson(
            method = "POST",
            url = sessionUrl,
            accessToken = accessToken,
            body = body,
            headers = headers,
            stage = GraphStage.CREATE_UPLOAD_SESSION,
        )
        val uploadUrl = runCatching { session.getString("uploadUrl") }.getOrElse {
            throw GraphFailure.Transient(it, GraphStage.CREATE_UPLOAD_SESSION, "upload_url_missing")
        }
        validateTransferOrigin(uploadUrl, GraphStage.CREATE_UPLOAD_SESSION)
        return uploadChunks(uploadUrl, content)
    }

    private suspend fun uploadChunks(uploadUrl: String, content: ByteArray): UploadResult {
        var offset = 0
        while (offset < content.size) {
            val endExclusive = minOf(offset + CHUNK_BYTES, content.size)
            val finalChunk = endExclusive == content.size
            val stage = if (finalChunk) GraphStage.UPLOAD_COMPLETION else GraphStage.UPLOAD_CHUNK
            val chunk = content.copyOfRange(offset, endExclusive)
            val response = requestRaw(
                method = "PUT",
                url = uploadUrl,
                accessToken = null,
                body = chunk,
                contentType = "application/octet-stream",
                headers = mapOf("Content-Range" to "bytes $offset-${endExclusive - 1}/${content.size}"),
                stage = stage,
                uploadOutcomeMayHaveCommitted = finalChunk,
            )
            if (response.code !in setOf(200, 201, 202)) ensureSuccess(response, stage)
            when (
                UploadChunkResponseValidator.validate(
                    response = response,
                    finalChunk = finalChunk,
                    nextExpectedOffset = endExclusive,
                    totalSize = content.size,
                )
            ) {
                UploadChunkDisposition.CONTINUE -> offset = endExclusive
                UploadChunkDisposition.COMPLETE_CONFIRMED -> return UploadResult(true)
                UploadChunkDisposition.COMPLETE_REQUIRES_CONTENT_VERIFICATION -> return UploadResult(false)
            }
        }
        throw GraphFailure.Transient(
            stage = GraphStage.UPLOAD_COMPLETION,
            diagnosticCode = "upload_loop_incomplete",
        )
    }

    private suspend fun requestJson(
        method: String,
        url: String,
        accessToken: String,
        stage: GraphStage,
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject {
        val response = requestRaw(
            method = method,
            url = url,
            accessToken = accessToken,
            body = body,
            contentType = body?.let { "application/json; charset=utf-8" },
            headers = headers,
            stage = stage,
        )
        ensureSuccess(response, stage)
        return try {
            JSONObject(response.body.toString(Charsets.UTF_8))
        } catch (exception: RuntimeException) {
            throw GraphFailure.Transient(exception, stage, "graph_json_invalid", response.code)
        }
    }

    private suspend fun requestRaw(
        method: String,
        url: String,
        accessToken: String?,
        body: ByteArray? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
        maximumResponseBytes: Int = 2 * 1024 * 1024,
        allowRedirect: Boolean = false,
        stage: GraphStage,
        uploadOutcomeMayHaveCommitted: Boolean = false,
    ): GraphHttpResponse = try {
        if (accessToken != null) CloudUrlPolicy.requireGraphApi(url)
        http.request(method, url, accessToken, body, contentType, headers, maximumResponseBytes)
    } catch (exception: GraphResponseTooLargeException) {
        throw exception
    } catch (exception: IOException) {
        if (uploadOutcomeMayHaveCommitted) throw GraphFailure.UploadOutcomeUnknown(exception)
        throw GraphFailure.Transient(exception, stage, "network_io")
    } catch (exception: IllegalArgumentException) {
        throw GraphFailure.Permanent(0, "Cloud URL rejected", stage, "cloud_url_rejected")
    }.also { response ->
        if (!allowRedirect || response.code !in REDIRECT_CODES) ensureSuccess(response, stage)
    }

    private fun ensureSuccess(response: GraphHttpResponse, stage: GraphStage) {
        if (response.code in 200..299) return
        when (response.code) {
            401, 403 -> throw GraphFailure.Authentication(response.code, stage)
            409, 412 -> throw GraphFailure.Conflict(stage, response.code)
            429 -> throw GraphFailure.RateLimited(parseRetryAfter(response.header("Retry-After")), stage)
            404 -> if (stage == GraphStage.UPLOAD_CHUNK || stage == GraphStage.UPLOAD_COMPLETION) {
                throw GraphFailure.Transient(stage = stage, diagnosticCode = "upload_session_expired", httpStatusCode = 404)
            } else {
                throw GraphFailure.Permanent(404, "Microsoft Graph item not found", stage)
            }
            408, 416, in 500..599 -> throw GraphFailure.Transient(
                stage = stage,
                diagnosticCode = when (response.code) {
                    408 -> "graph_timeout"
                    416 -> "upload_range_rejected"
                    else -> "graph_server_${response.code}"
                },
                httpStatusCode = response.code,
            )
            else -> throw GraphFailure.Permanent(response.code, "Microsoft Graph HTTP ${response.code}", stage)
        }
    }

    private fun validateTransferOrigin(url: String, stage: GraphStage) {
        try {
            CloudUrlPolicy.requireMicrosoftTransfer(url)
        } catch (exception: CloudOriginRejectedException) {
            throw GraphFailure.TransferOriginRejected(stage, exception.safeHost)
        } catch (_: IllegalArgumentException) {
            throw GraphFailure.TransferOriginRejected(stage, null)
        }
    }

    private fun JSONObject.toDriveItem(stage: GraphStage): DriveItem = try {
        DriveItem(
            id = getString("id"),
            name = optString("name"),
            eTag = optString("eTag").takeIf(String::isNotBlank),
            isFolder = has("folder") && !isNull("folder"),
        )
    } catch (exception: RuntimeException) {
        throw GraphFailure.Transient(exception, stage, "drive_item_invalid")
    }

    private fun segment(value: String): String = URLEncoder
        .encode(value, StandardCharsets.UTF_8.name())
        .replace("+", "%20")

    companion object {
        private const val GRAPH_BASE = "https://graph.microsoft.com/v1.0"
        private const val MAX_HISTORY_BYTES = 50 * 1024 * 1024
        internal const val CHUNK_BYTES = 5 * 1024 * 1024
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal fun parseRetryAfter(value: String?, nowUtcMs: Long = System.currentTimeMillis()): Long? {
            value ?: return null
            value.trim().toLongOrNull()?.let { return it.coerceAtLeast(0L) }
            return runCatching {
                val retryAt = ZonedDateTime.parse(value.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli()
                ((retryAt - nowUtcMs + 999L) / 1_000L).coerceAtLeast(0L)
            }.getOrNull()
        }
    }
}

internal enum class UploadChunkDisposition {
    CONTINUE,
    COMPLETE_CONFIRMED,
    COMPLETE_REQUIRES_CONTENT_VERIFICATION,
}

internal object UploadChunkResponseValidator {
    fun validate(
        response: GraphHttpResponse,
        finalChunk: Boolean,
        nextExpectedOffset: Int,
        totalSize: Int,
    ): UploadChunkDisposition {
        if (!finalChunk) {
            if (response.code != 202) {
                throw incomplete("upload_intermediate_status", response.code, GraphStage.UPLOAD_CHUNK)
            }
            val body = response.jsonOrIncomplete(GraphStage.UPLOAD_CHUNK)
            val ranges = body.optJSONArray("nextExpectedRanges")
                ?: throw incomplete("upload_range_missing", response.code, GraphStage.UPLOAD_CHUNK)
            val expectedPrefix = "$nextExpectedOffset-"
            val expectedRangePresent = (0 until ranges.length()).any { index ->
                ranges.optString(index).startsWith(expectedPrefix)
            }
            if (!expectedRangePresent) {
                throw incomplete("upload_range_unexpected", response.code, GraphStage.UPLOAD_CHUNK)
            }
            return UploadChunkDisposition.CONTINUE
        }

        if (response.code == 202) {
            throw incomplete("upload_incomplete_202", 202, GraphStage.UPLOAD_COMPLETION)
        }
        if (response.code !in setOf(200, 201)) {
            throw incomplete("upload_completion_status", response.code, GraphStage.UPLOAD_COMPLETION)
        }
        val item = runCatching { JSONObject(response.body.toString(Charsets.UTF_8)) }.getOrNull()
            ?: return UploadChunkDisposition.COMPLETE_REQUIRES_CONTENT_VERIFICATION
        val metadataConfirmed = item.optString("id").isNotBlank() &&
            item.has("file") && !item.isNull("file") &&
            item.optLong("size", -1L) == totalSize.toLong()
        return if (metadataConfirmed) {
            UploadChunkDisposition.COMPLETE_CONFIRMED
        } else {
            UploadChunkDisposition.COMPLETE_REQUIRES_CONTENT_VERIFICATION
        }
    }

    private fun GraphHttpResponse.jsonOrIncomplete(stage: GraphStage): JSONObject = try {
        JSONObject(body.toString(Charsets.UTF_8))
    } catch (exception: RuntimeException) {
        throw GraphFailure.Transient(exception, stage, "upload_response_invalid", code)
    }

    private fun incomplete(code: String, status: Int?, stage: GraphStage): GraphFailure.Transient =
        GraphFailure.Transient(
            cause = UploadIncompleteException(),
            stage = stage,
            diagnosticCode = code,
            httpStatusCode = status,
        )
}

internal class UploadIncompleteException : Exception("Microsoft Graph upload did not confirm file completion")
