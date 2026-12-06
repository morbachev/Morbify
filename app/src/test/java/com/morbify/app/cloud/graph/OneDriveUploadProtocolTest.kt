package com.morbify.app.cloud.graph

import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import org.junit.Test

class OneDriveUploadProtocolTest {
    @Test
    fun intermediate202WithExpectedRangeIsAccepted() {
        UploadChunkResponseValidator.validate(
            response(202, """{"nextExpectedRanges":["5242880-"]}"""),
            finalChunk = false,
            nextExpectedOffset = 5_242_880,
            totalSize = 6_000_000,
        )
    }

    @Test
    fun final202IsNeverTreatedAsCompleted() {
        assertThrows(GraphFailure.Transient::class.java) {
            UploadChunkResponseValidator.validate(
                response(202, """{"nextExpectedRanges":["6000000-"]}"""),
                finalChunk = true,
                nextExpectedOffset = 6_000_000,
                totalSize = 6_000_000,
            )
        }
    }

    @Test
    fun final200RequiresCompletedDriveItemAndExactSize() {
        assertEquals(UploadChunkDisposition.COMPLETE_CONFIRMED, UploadChunkResponseValidator.validate(
            response(200, """{"id":"item-id","size":6000000,"file":{}}"""),
            finalChunk = true,
            nextExpectedOffset = 6_000_000,
            totalSize = 6_000_000,
        ))

        assertEquals(
            UploadChunkDisposition.COMPLETE_REQUIRES_CONTENT_VERIFICATION,
            UploadChunkResponseValidator.validate(
                response(200, """{"nextExpectedRanges":["0-"]}"""),
                finalChunk = true,
                nextExpectedOffset = 6_000_000,
                totalSize = 6_000_000,
            ),
        )
        assertEquals(
            UploadChunkDisposition.COMPLETE_REQUIRES_CONTENT_VERIFICATION,
            UploadChunkResponseValidator.validate(
                response(201, """{"id":"item-id","size":5999999,"file":{}}"""),
                finalChunk = true,
                nextExpectedOffset = 6_000_000,
                totalSize = 6_000_000,
            ),
        )
    }

    @Test
    fun prematureCompletionResponseForIntermediateChunkIsRejected() {
        assertThrows(GraphFailure.Transient::class.java) {
            UploadChunkResponseValidator.validate(
                response(201, """{"id":"item-id","size":6000000,"file":{}}"""),
                finalChunk = false,
                nextExpectedOffset = 5_242_880,
                totalSize = 6_000_000,
            )
        }
    }

    @Test
    fun retryAfterSupportsSecondsAndHttpDate() {
        assertEquals(120L, OneDriveGraphClient.parseRetryAfter("120", nowUtcMs = 0L))
        assertEquals(
            60L,
            OneDriveGraphClient.parseRetryAfter(
                "Thu, 01 Jan 1970 00:01:00 GMT",
                nowUtcMs = 0L,
            ),
        )
    }

    @Test
    fun configuredChunkSizeIsA320KiBMultiple() {
        assertEquals(0, OneDriveGraphClient.CHUNK_BYTES % 327_680)
    }

    private fun response(code: Int, body: String) = GraphHttpResponse(
        code = code,
        headers = emptyMap(),
        body = body.toByteArray(),
    )
}
