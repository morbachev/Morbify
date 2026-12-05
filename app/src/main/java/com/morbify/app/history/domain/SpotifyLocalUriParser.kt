package com.morbify.app.history.domain

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class SpotifyLocalMetadata(
    val artistName: String?,
    val albumName: String?,
    val trackName: String?,
    val durationMs: Long?,
)

object SpotifyLocalUriParser {
    private const val PREFIX = "spotify:local:"

    fun parse(uri: String?): SpotifyLocalMetadata? {
        if (uri == null || !uri.startsWith(PREFIX, ignoreCase = true)) return null
        val fields = uri.substring(PREFIX.length).split(':')
        if (fields.size != 4) return null
        return runCatching {
            val durationSeconds = fields[3].toLongOrNull()?.takeIf { it >= 0L }
            SpotifyLocalMetadata(
                artistName = decode(fields[0]),
                albumName = decode(fields[1]),
                trackName = decode(fields[2]),
                durationMs = durationSeconds?.let { Math.multiplyExact(it, 1_000L) },
            )
        }.getOrNull()
    }

    private fun decode(value: String): String? = URLDecoder
        .decode(value, StandardCharsets.UTF_8.name())
        .trim()
        .takeIf(String::isNotEmpty)
}

fun TrackDescriptor.withSpotifyLocalUriFallback(): TrackDescriptor {
    val local = SpotifyLocalUriParser.parse(mediaId) ?: return this
    return copy(
        trackName = trackName ?: local.trackName,
        artistName = artistName ?: local.artistName,
        albumName = albumName ?: local.albumName,
        durationMs = durationMs?.takeIf { it > 0L } ?: local.durationMs,
    )
}
