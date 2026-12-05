package com.morbify.app.cloud.graph

import java.net.URI

internal object CloudUrlPolicy {
    private const val GRAPH_HOST = "graph.microsoft.com"
    private val TRANSFER_HOST_SUFFIXES = setOf(
        "1drv.com",
        "livefilestore.com",
        "onedrive.com",
        "sharepoint.com",
        "sharepoint-df.com",
        "storage.live.com",
        "blob.core.windows.net",
    )

    fun requireGraphApi(url: String) {
        val uri = validatedHttpsUri(url)
        require(uri.host.equals(GRAPH_HOST, ignoreCase = true)) {
            "Morbify refuses to send Microsoft Graph credentials outside the Graph origin"
        }
    }

    fun requireMicrosoftTransfer(url: String) {
        val uri = validatedHttpsUri(url)
        val host = uri.host.lowercase()
        require(TRANSFER_HOST_SUFFIXES.any { host == it || host.endsWith(".$it") }) {
            "Morbify refuses an unrecognized Microsoft file-transfer origin"
        }
    }

    private fun validatedHttpsUri(url: String): URI {
        val uri = runCatching { URI(url) }.getOrElse {
            throw IllegalArgumentException("Invalid cloud URL")
        }
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "Morbify refuses non-HTTPS cloud requests"
        }
        require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null) {
            "Morbify refuses malformed cloud origins"
        }
        require(uri.port == -1 || uri.port == 443) {
            "Morbify refuses nonstandard cloud ports"
        }
        return uri
    }
}
