package com.morbify.app.history.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyLocalUriParserTest {
    @Test
    fun `parses the documented local URI fields`() {
        val parsed = SpotifyLocalUriParser.parse(
            "spotify:local:David+Wise:Donkey+Kong+Country%3A+Tropical+Freeze:Snomads+Island:127",
        )!!

        assertEquals("David Wise", parsed.artistName)
        assertEquals("Donkey Kong Country: Tropical Freeze", parsed.albumName)
        assertEquals("Snomads Island", parsed.trackName)
        assertEquals(127_000L, parsed.durationMs)
    }

    @Test
    fun `empty URI album remains null and is not inferred`() {
        val parsed = SpotifyLocalUriParser.parse("spotify:local:Artist::Title:188")!!

        assertEquals("Artist", parsed.artistName)
        assertNull(parsed.albumName)
        assertEquals("Title", parsed.trackName)
    }

    @Test
    fun `URI only fills missing MediaSession values`() {
        val descriptor = TrackDescriptor(
            trackName = "Session title",
            artistName = "Session artist",
            albumName = null,
            albumArtistName = null,
            mediaId = "spotify:local:URI+Artist:URI+Album:URI+Title:127",
            durationMs = 127_456L,
        ).withSpotifyLocalUriFallback()

        assertEquals("Session title", descriptor.trackName)
        assertEquals("Session artist", descriptor.artistName)
        assertEquals("URI Album", descriptor.albumName)
        assertEquals(127_456L, descriptor.durationMs)
        assertNull(descriptor.albumArtistName)
    }

    @Test
    fun `malformed or non-local identifiers are ignored`() {
        assertNull(SpotifyLocalUriParser.parse("spotify:track:abc"))
        assertNull(SpotifyLocalUriParser.parse("spotify:local:too:few:parts"))
        assertNull(SpotifyLocalUriParser.parse("spotify:local:bad%ZZ:album:title:10"))
    }
}
