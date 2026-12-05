package com.morbify.app.cloud.graph

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

internal data class GraphHttpResponse(
    val code: Int,
    val headers: Map<String, List<String>>,
    val body: ByteArray,
) {
    fun header(name: String): String? = headers.entries
        .firstOrNull { it.key.equals(name, ignoreCase = true) }
        ?.value
        ?.firstOrNull()
}

open class GraphHttpClient {
    internal open suspend fun request(
        method: String,
        url: String,
        accessToken: String? = null,
        body: ByteArray? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
        maximumResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
    ): GraphHttpResponse = withContext(Dispatchers.IO) {
        if (accessToken != null) CloudUrlPolicy.requireGraphApi(url)
        val parsedUrl = URL(url)
        require(parsedUrl.protocol.equals("https", ignoreCase = true)) {
            "Morbify refuses non-HTTPS cloud requests"
        }
        val connection = (parsedUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json")
            if (accessToken != null) setRequestProperty("Authorization", "Bearer $accessToken")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            headers.forEach(::setRequestProperty)
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val responseBody = stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maximumResponseBytes) throw GraphResponseTooLargeException()
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            val responseHeaders = connection.headerFields.entries
                .filter { it.key != null }
                .associate { it.key to it.value }
            GraphHttpResponse(code, responseHeaders, responseBody)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val DEFAULT_MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}

class GraphResponseTooLargeException : Exception("Graph response exceeded the safe size limit")
