package com.morbify.app.cloud.graph

import org.junit.Assert.assertThrows
import org.junit.Test

class CloudUrlPolicyTest {
    @Test
    fun tokenBearingRequestsAreRestrictedToExactGraphOrigin() {
        CloudUrlPolicy.requireGraphApi("https://graph.microsoft.com/v1.0/me/drive")

        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireGraphApi("https://graph.microsoft.com.evil.example/v1.0/me")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireGraphApi("http://graph.microsoft.com/v1.0/me")
        }
    }

    @Test
    fun preauthenticatedTransferRequiresRecognizedMicrosoftHttpsOrigin() {
        CloudUrlPolicy.requireMicrosoftTransfer("https://my.microsoftpersonalcontent.com/")
        CloudUrlPolicy.requireMicrosoftTransfer("https://sn3302.up.1drv.com/up/opaque-token")
        CloudUrlPolicy.requireMicrosoftTransfer("https://public.dm.files.1drv.com/content")
        CloudUrlPolicy.requireMicrosoftTransfer("https://storage.onedrive.live.com/items/content")

        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://1drv.com.evil.example/up/token")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://user@sn3302.up.1drv.com/up/token")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://sn3302.up.1drv.com:8443/up/token")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("http://my.microsoftpersonalcontent.com/content")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://my.microsoftpersonalcontent.com:8443/content")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://user@my.microsoftpersonalcontent.com/content")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://evil.my.microsoftpersonalcontent.com/content")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CloudUrlPolicy.requireMicrosoftTransfer("https://my.microsoftpersonalcontent.com.evil.example/content")
        }
    }
}
