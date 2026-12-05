package com.morbify.app.cloud.graph

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class DriveItem(
    val id: String,
    val name: String,
    val eTag: String?,
    val isFolder: Boolean,
)

sealed class GraphFailure(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Authentication(val statusCode: Int) : GraphFailure("Microsoft authentication is required")
    class Conflict : GraphFailure("OneDrive item changed concurrently")
    class RateLimited(val retryAfterSeconds: Long?) : GraphFailure("Microsoft Graph rate limit")
    class Transient(cause: Throwable? = null) : GraphFailure("Temporary Microsoft Graph failure", cause)
    class Permanent(val statusCode: Int, message: String) : GraphFailure(message)
}

class OneDriveGraphClient(private val http: GraphHttpClient = GraphHttpClient()) {
    suspend fun appRoot(accessToken: String): DriveItem =
        requestJson("GET", "$GRAPH_BASE/me/drive/special/approot", accessToken = accessToken).toDriveItem()

    suspend fun listChildren(accessToken: String, parentId: String): List<DriveItem> {
        val items = mutableListOf<DriveItem>()
        var nextUrl: String? = "$GRAPH_BASE/me/drive/items/${segment(parentId)}/children?%24select=id,name,eTag,folder,file&%24top=200"
        while (nextUrl != null) {
            CloudUrlPolicy.requireGraphApi(nextUrl)
            val response = requestJson("GET", nextUrl, accessToken = accessToken)
            val values = response.getJSONArray("value")
            repeat(values.length()) { index -> items += values.getJSONObject(index).toDriveItem() }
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
            ).toDriveItem()
        } catch (_: GraphFailure.Conflict) {
            listChildren(accessToken, rootId).firstOrNull { it.name == year && it.isFolder }
                ?: throw GraphFailure.Transient()
        }
    }

    suspend fun download(accessToken: String, itemId: String): String {
        val first = requestRaw(
            method = "GET",
            url = "$GRAPH_BASE/me/drive/items/${segment(itemId)}/content",
            accessToken = accessToken,
            maximumResponseBytes = MAX_HISTORY_BYTES,
            allowRedirect = true,
        )
        val response = if (first.code in 300..399) {
            val location = first.header("Location") ?: throw GraphFailure.Transient()
            try {
                CloudUrlPolicy.requireMicrosoftTransfer(location)
            } catch (exception: IllegalArgumentException) {
                throw GraphFailure.Transient(exception)
            }
            requestRaw(
                method = "GET",
                url = location,
                accessToken = null,
                maximumResponseBytes = MAX_HISTORY_BYTES,
            )
        } else {
            first
        }
        ensureSuccess(response)
        return response.body.toString(Charsets.UTF_8)
    }

    suspend fun uploadSafely(
        accessToken: String,
        parentId: String,
        fileName: String,
        existing: DriveItem?,
        content: ByteArray,
    ) {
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
        )
        val uploadUrl = session.getString("uploadUrl")
        try {
            CloudUrlPolicy.requireMicrosoftTransfer(uploadUrl)
        } catch (exception: IllegalArgumentException) {
            throw GraphFailure.Transient(exception)
        }
        uploadChunks(uploadUrl, content)
    }

    private suspend fun uploadChunks(uploadUrl: String, content: ByteArray) {
        if (content.isEmpty()) throw GraphFailure.Transient(UploadIncompleteException())
        var offset = 0
        while (offset < content.size) {
            val endExclusive = minOf(offset + CHUNK_BYTES, content.size)
            val chunk = content.copyOfRange(offset, endExclusive)
            val response = requestRaw(
                method = "PUT",
                url = uploadUrl,
                accessToken = null,
                body = chunk,
                contentType = "application/octet-stream",
                headers = mapOf(
                    "Content-Range" to "bytes $offset-${endExclusive - 1}/${content.size}",
                ),
            )
            if (response.code !in setOf(200, 201, 202)) ensureSuccess(response)
            UploadChunkResponseValidator.validate(
                response = response,
                finalChunk = endExclusive == content.size,
                nextExpectedOffset = endExclusive,
                totalSize = content.size,
            )
            offset = endExclusive
        }
    }

    private suspend fun requestJson(
        method: String,
        url: String,
        accessToken: String,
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
        )
        ensureSuccess(response)
        return try {
            JSONObject(response.body.toString(Charsets.UTF_8))
        } catch (exception: RuntimeException) {
            throw GraphFailure.Transient(exception)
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
    ): GraphHttpResponse = try {
        if (accessToken != null) CloudUrlPolicy.requireGraphApi(url)
        http.request(method, url, accessToken, body, contentType, headers, maximumResponseBytes)
    } catch (exception: GraphResponseTooLargeException) {
        throw exception
    } catch (exception: IOException) {
        throw GraphFailure.Transient(exception)
    }.also { response ->
        if (!allowRedirect || response.code !in 300..399) ensureSuccess(response)
    }

    private fun ensureSuccess(response: GraphHttpResponse) {
        if (response.code in 200..299) return
        when (response.code) {
            401, 403 -> throw GraphFailure.Authentication(response.code)
            409, 412 -> throw GraphFailure.Conflict()
            429 -> throw GraphFailure.RateLimited(response.header("Retry-After")?.toLongOrNull())
            in 500..599 -> throw GraphFailure.Transient()
            else -> throw GraphFailure.Permanent(response.code, "Microsoft Graph HTTP ${response.code}")
        }
    }

    private fun JSONObject.toDriveItem(): DriveItem = DriveItem(
        id = getString("id"),
        name = optString("name"),
        eTag = optString("eTag").takeIf(String::isNotBlank),
        isFolder = has("folder") && !isNull("folder"),
    )

    private fun segment(value: String): String = URLEncoder
        .encode(value, StandardCharsets.UTF_8.name())
        .replace("+", "%20")

    companion object {
        private const val GRAPH_BASE = "https://graph.microsoft.com/v1.0"
        private const val MAX_HISTORY_BYTES = 50 * 1024 * 1024
        private const val CHUNK_BYTES = 5 * 1024 * 1024
    }
}

internal object UploadChunkResponseValidator {
    fun validate(
        response: GraphHttpResponse,
        finalChunk: Boolean,
        nextExpectedOffset: Int,
        totalSize: Int,
    ) {
        if (!finalChunk) {
            if (response.code != 202) throw GraphFailure.Transient(UploadIncompleteException())
            val body = response.jsonOrIncomplete()
            val ranges = body.optJSONArray("nextExpectedRanges")
                ?: throw GraphFailure.Transient(UploadIncompleteException())
            val expectedPrefix = "$nextExpectedOffset-"
            val expectedRangePresent = (0 until ranges.length()).any { index ->
                ranges.optString(index).startsWith(expectedPrefix)
            }
            if (!expectedRangePresent) throw GraphFailure.Transient(UploadIncompleteException())
            return
        }

        if (response.code !in setOf(200, 201)) {
            throw GraphFailure.Transient(UploadIncompleteException())
        }
        val item = response.jsonOrIncomplete()
        val completed = item.optString("id").isNotBlank() &&
            item.has("file") && !item.isNull("file") &&
            item.optLong("size", -1L) == totalSize.toLong()
        if (!completed) throw GraphFailure.Transient(UploadIncompleteException())
    }

    private fun GraphHttpResponse.jsonOrIncomplete(): JSONObject = try {
        JSONObject(body.toString(Charsets.UTF_8))
    } catch (exception: RuntimeException) {
        throw GraphFailure.Transient(UploadIncompleteException(exception))
    }
}

internal class UploadIncompleteException(cause: Throwable? = null) :
    Exception("Microsoft Graph upload did not confirm file completion", cause)
