package com.morbify.app.cloud.graph

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OneDriveGraphClientTransferTest {
    @Test
    fun microsoftPersonalContentDownloadRedirectIsAllowedWithoutGraphBearerToken() {
        val http = QueueHttpClient(
            response(
                302,
                headers = mapOf("Location" to listOf("https://my.microsoftpersonalcontent.com/download/opaque-token")),
            ),
            response(200, "{\"ok\":true}"),
        )

        val content = runBlocking {
            OneDriveGraphClient(http).download("graph-token", "item-id")
        }

        assertEquals("{\"ok\":true}", content)
        assertEquals(listOf("graph-token", null), http.accessTokens)
    }

    @Test
    fun unrecognizedDownloadRedirectIsRejectedBeforeTransferRequest() {
        val http = QueueHttpClient(
            response(
                302,
                headers = mapOf("Location" to listOf("https://my.microsoftpersonalcontent.com.evil.example/file")),
            ),
        )

        assertThrows(GraphFailure.TransferOriginRejected::class.java) {
            runBlocking {
                OneDriveGraphClient(http).download("graph-token", "item-id")
            }
        }

        assertEquals(listOf("graph-token"), http.accessTokens)
    }

    private fun response(
        code: Int,
        body: String = "",
        headers: Map<String, List<String>> = emptyMap(),
    ) = GraphHttpResponse(code, headers, body.toByteArray())

    private class QueueHttpClient(vararg outcomes: GraphHttpResponse) : GraphHttpClient() {
        private val remaining = ArrayDeque(outcomes.toList())
        val accessTokens = mutableListOf<String?>()

        override suspend fun request(
            method: String,
            url: String,
            accessToken: String?,
            body: ByteArray?,
            contentType: String?,
            headers: Map<String, String>,
            maximumResponseBytes: Int,
        ): GraphHttpResponse {
            accessTokens += accessToken
            return remaining.removeFirst()
        }
    }
}
