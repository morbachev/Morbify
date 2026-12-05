package com.morbify.app.cloud.auth

import com.morbify.app.cloud.graph.GraphFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthDiagnosticsTest {
    @Test
    fun configurationFailureKeepsTheExactStageAndSafeCode() {
        val failure = AuthenticationStageException(
            AuthenticationStage.CONFIG_VALIDATION,
            AuthenticationConfigurationException("APK_SIGNATURE_HASH_MISMATCH"),
        )

        val diagnostic = failure.toSafeAuthDiagnostic(AuthenticationStage.INTERACTIVE_AUTH, nowUtcMs = 123L)

        assertEquals(AuthenticationStage.CONFIG_VALIDATION, diagnostic.stage)
        assertEquals("APK_SIGNATURE_HASH_MISMATCH", diagnostic.errorCode)
        assertEquals(123L, diagnostic.occurredAtUtcMs)
    }

    @Test
    fun graphFailureRetainsOnlyStatusAndClassification() {
        val failure = AuthenticationStageException(
            AuthenticationStage.GRAPH_CONNECTIVITY,
            GraphFailure.Authentication(403),
        )

        val diagnostic = failure.toSafeAuthDiagnostic(AuthenticationStage.INTERACTIVE_AUTH)

        assertEquals("GRAPH_AUTH_403", diagnostic.errorCode)
        assertEquals(403, diagnostic.httpStatusCode)
        assertEquals(AuthenticationStage.GRAPH_CONNECTIVITY, diagnostic.stage)
    }

    @Test
    fun reportNeverCopiesExceptionMessageOrAccountData() {
        val sensitiveMessage = "AADSTS7000218 user@example.com access_token=secret-value"
        val diagnostic = RuntimeException(sensitiveMessage)
            .toSafeAuthDiagnostic(AuthenticationStage.INTERACTIVE_AUTH, nowUtcMs = 1_000L)
        val report = buildSafeAuthenticationReport(
            diagnostic,
            AuthConfigurationSnapshot(
                packageName = MicrosoftAuthManager.PACKAGE_NAME,
                actualSignatureHash = MicrosoftAuthManager.SIGNATURE_HASH,
                expectedSignatureHash = MicrosoftAuthManager.SIGNATURE_HASH,
                manifestRedirectHandledByMsal = true,
                clientIdConfigured = true,
            ),
        )

        assertEquals("AADSTS7000218", diagnostic.aadstsCode)
        assertFalse(report.contains("user@example.com"))
        assertFalse(report.contains("secret-value"))
        assertFalse(report.contains("access_token"))
        assertTrue(report.contains("diagnostic_contains_tokens=false"))
        assertTrue(report.contains("graph_scope=Files.ReadWrite.AppFolder"))
    }

    @Test
    fun redirectEncodingMatchesMsalRequirements() {
        assertEquals(
            "msauth://com.morbify.app/HIk+yPLE+VHsmvAD7o3808aFIC8=",
            MicrosoftAuthManager.MANIFEST_REDIRECT_URI,
        )
        assertEquals(
            "msauth://com.morbify.app/HIk%2ByPLE%2BVHsmvAD7o3808aFIC8%3D",
            MicrosoftAuthManager.MSAL_REDIRECT_URI,
        )
        assertEquals(listOf("Files.ReadWrite.AppFolder"), MicrosoftAuthManager.SCOPES)
        assertEquals("PersonalMicrosoftAccount", MicrosoftAuthManager.AUTHORITY_AUDIENCE)
        assertEquals("SINGLE", MicrosoftAuthManager.ACCOUNT_MODE)
    }
}
