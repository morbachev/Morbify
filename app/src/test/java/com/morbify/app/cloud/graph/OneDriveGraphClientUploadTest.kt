package com.morbify.app.cloud.graph

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class OneDriveGraphClientUploadTest {
    @Test
    fun final202KeepsUploadIncomplete() {
        val content = "history".toByteArray()
        val client = OneDriveGraphClient(
            QueueHttpClient(
                sessionResponse(),
                response(202, """{"nextExpectedRanges":["${content.size}-"]}"""),
            ),
        )

        assertThrows(GraphFailure.Transient::class.java) {
            runBlocking {
                client.uploadSafely("token", "root-id", "2026-12.json", null, content)
            }
        }
    }

    @Test
    fun final201WithDriveItemConfirmsUpload() {
        val content = "history".toByteArray()
        val client = OneDriveGraphClient(
            QueueHttpClient(
                sessionResponse(),
                response(201, """{"id":"item-id","size":${content.size},"file":{}}"""),
            ),
        )

        val result = runBlocking {
            client.uploadSafely("token", "root-id", "2026-12.json", null, content)
        }
        org.junit.Assert.assertTrue(result.completionMetadataConfirmed)
    }

    @Test
    fun final201WithoutCompleteMetadataRequiresGraphContentVerification() {
        val content = "history".toByteArray()
        val client = OneDriveGraphClient(
            QueueHttpClient(
                sessionResponse(),
                response(201, """{"id":"item-id"}"""),
            ),
        )

        val result = runBlocking {
            client.uploadSafely("token", "root-id", "2026-12.json", null, content)
        }
        org.junit.Assert.assertFalse(result.completionMetadataConfirmed)
    }

    @Test
    fun finalConflictIsNotReportedAsCompleted() {
        val client = OneDriveGraphClient(QueueHttpClient(sessionResponse(), response(409, "{}")))

        assertThrows(GraphFailure.Conflict::class.java) {
            runBlocking {
                client.uploadSafely("token", "root-id", "2026-12.json", null, "history".toByteArray())
            }
        }
    }

    @Test
    fun interruptedTransferIsRetryableAndNotCompleted() {
        val client = OneDriveGraphClient(QueueHttpClient(sessionResponse(), IOException("offline")))

        assertThrows(GraphFailure.UploadOutcomeUnknown::class.java) {
            runBlocking {
                client.uploadSafely("token", "root-id", "2026-12.json", null, "history".toByteArray())
            }
        }
    }

    @Test
    fun transferUploadDoesNotSendGraphBearerToken() {
        val content = "history".toByteArray()
        val http = QueueHttpClient(
            sessionResponse("https://my.microsoftpersonalcontent.com/upload/opaque-session"),
            response(201, """{"id":"item-id","size":${content.size},"file":{}}"""),
        )

        val result = runBlocking {
            OneDriveGraphClient(http).uploadSafely("graph-token", "root-id", "2026-12.json", null, content)
        }

        assertEquals(true, result.completionMetadataConfirmed)
        assertEquals(listOf("graph-token", null), http.accessTokens)
    }

    private fun sessionResponse(url: String = "https://sn3302.up.1drv.com/up/opaque-session") = response(
        200,
        """{"uploadUrl":"$url"}""",
    )

    private fun response(code: Int, body: String) = GraphHttpResponse(
        code = code,
        headers = emptyMap(),
        body = body.toByteArray(),
    )

    private class QueueHttpClient(vararg outcomes: Any) : GraphHttpClient() {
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
            return when (val outcome = remaining.removeFirst()) {
                is IOException -> throw outcome
                is GraphHttpResponse -> outcome
                else -> error("Unexpected fake response")
            }
        }
    }
}
