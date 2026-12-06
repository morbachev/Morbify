package com.morbify.app.cloud.sync

import com.morbify.app.cloud.graph.GraphFailure
import com.morbify.app.cloud.graph.UploadResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class UploadCommitRecoveryTest {
    @Test
    fun successfulUploadSkipsRedundantVerification() = runBlocking {
        var uploadCalls = 0
        var verifyCalls = 0

        UploadCommitRecovery.uploadThenVerify(
            upload = { uploadCalls += 1; UploadResult(completionMetadataConfirmed = true) },
            verify = { verifyCalls += 1 },
        )

        assertEquals(1, uploadCalls)
        assertEquals(0, verifyCalls)
    }

    @Test
    fun lostFinalResponseRecoversThroughContentVerificationWithoutReupload() = runBlocking {
        var uploadCalls = 0
        var verifyCalls = 0

        UploadCommitRecovery.uploadThenVerify(
            upload = {
                uploadCalls += 1
                throw GraphFailure.UploadOutcomeUnknown(IOException("response lost"))
            },
            verify = { verifyCalls += 1 },
        )

        assertEquals(1, uploadCalls)
        assertEquals(1, verifyCalls)
    }

    @Test
    fun verificationFailureIsNotReportedAsCompleted() {
        assertThrows(GraphFailure.Transient::class.java) {
            runBlocking {
                UploadCommitRecovery.uploadThenVerify(
                    upload = { UploadResult(completionMetadataConfirmed = false) },
                    verify = {
                        throw GraphFailure.Transient(diagnosticCode = "uploaded_content_mismatch")
                    },
                )
            }
        }
    }
}
