package com.morbify.app.diagnostics

internal object SafeText {
    private const val MAX_TEXT_LENGTH = 512

    fun text(value: CharSequence?): String? {
        val normalized = value
            ?.toString()
            ?.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        if (looksLikePath(normalized)) return "[redacted-path]"
        return normalized.take(MAX_TEXT_LENGTH)
    }

    fun mediaIdentifier(value: String?): String? {
        val normalized = text(value) ?: return null
        return when {
            normalized.startsWith("spotify:", ignoreCase = true) -> normalized
            normalized.startsWith("file:", ignoreCase = true) -> "[redacted-path]"
            normalized.startsWith("content:", ignoreCase = true) -> "[redacted-content-uri]"
            looksLikePath(normalized) -> "[redacted-path]"
            else -> normalized
        }
    }

    private fun looksLikePath(value: String): Boolean =
        value.startsWith("/") ||
            Regex("^[A-Za-z]:[\\\\/].*").matches(value) ||
            value.startsWith("file://", ignoreCase = true)
}
