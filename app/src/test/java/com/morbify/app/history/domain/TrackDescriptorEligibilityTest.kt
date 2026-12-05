package com.morbify.app.history.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackDescriptorEligibilityTest {
    @Test
    fun trackAndLocalUrisRemainEligible() {
        assertTrue(descriptor("spotify:track:abc").isUsable)
        assertTrue(descriptor("spotify:local:Artist:Album:Title:180").isUsable)
    }

    @Test
    fun identifiedNonMusicSpotifyUrisAreRejected() {
        listOf("episode", "show", "chapter", "audiobook", "podcast", "ad", "advertisement")
            .forEach { type ->
                val descriptor = descriptor("spotify:$type:value")
                assertFalse("spotify:$type must be excluded", descriptor.isUsable)
                assertTrue(descriptor.isExplicitlyExcluded)
                assertNull(descriptor.spotifyTrackUri)
            }
    }

    @Test
    fun missingUriDoesNotRejectAnOtherwiseUsableSong() {
        assertTrue(descriptor(null).isUsable)
    }

    @Test
    fun unknownSpotifyNamespaceIsNotGuessedToBeNonMusic() {
        assertTrue(descriptor("spotify:unknown:value").isUsable)
    }

    private fun descriptor(mediaId: String?) = TrackDescriptor(
        trackName = "Title",
        artistName = "Artist",
        albumName = "Album",
        albumArtistName = null,
        mediaId = mediaId,
        durationMs = 180_000,
    )
}
