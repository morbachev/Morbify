package com.morbify.app.cloud.graph

import org.junit.Assert.assertThrows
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
        UploadChunkResponseValidator.validate(
            response(200, """{"id":"item-id","size":6000000,"file":{}}"""),
            finalChunk = true,
            nextExpectedOffset = 6_000_000,
            totalSize = 6_000_000,
        )

        assertThrows(GraphFailure.Transient::class.java) {
            UploadChunkResponseValidator.validate(
                response(200, """{"nextExpectedRanges":["0-"]}"""),
                finalChunk = true,
                nextExpectedOffset = 6_000_000,
                totalSize = 6_000_000,
            )
        }
        assertThrows(GraphFailure.Transient::class.java) {
            UploadChunkResponseValidator.validate(
                response(201, """{"id":"item-id","size":5999999,"file":{}}"""),
                finalChunk = true,
                nextExpectedOffset = 6_000_000,
                totalSize = 6_000_000,
            )
        }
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

    private fun response(code: Int, body: String) = GraphHttpResponse(
        code = code,
        headers = emptyMap(),
        body = body.toByteArray(),
    )
}
