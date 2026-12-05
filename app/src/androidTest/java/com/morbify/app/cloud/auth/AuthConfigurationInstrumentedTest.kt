package com.morbify.app.cloud.auth

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthConfigurationInstrumentedTest {
    @Test
    fun installedApkSignatureAndRedirectHandlerMatchMsalConfiguration() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = MicrosoftAuthManager(context, CloudPreferences(context))

        val snapshot = manager.configurationSnapshot()

        assertEquals(MicrosoftAuthManager.PACKAGE_NAME, snapshot.packageName)
        assertEquals(MicrosoftAuthManager.SIGNATURE_HASH, snapshot.actualSignatureHash)
        assertTrue(snapshot.signatureMatches)
        assertTrue(snapshot.manifestRedirectHandledByMsal)
    }
}
