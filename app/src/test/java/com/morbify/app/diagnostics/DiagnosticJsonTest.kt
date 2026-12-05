package com.morbify.app.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticJsonTest {
    @Test
    fun `encode preserves null booleans and numbers`() {
        val encoded = DiagnosticJson.encode(
            linkedMapOf(
                "missing" to null,
                "enabled" to true,
                "position" to 123L,
            ),
        )

        assertEquals("{\"missing\":null,\"enabled\":true,\"position\":123}", encoded)
    }

    @Test
    fun `encode escapes JSON control characters`() {
        val encoded = DiagnosticJson.encode(mapOf("value" to "quote=\" slash=\\ newline=\n"))

        assertEquals("{\"value\":\"quote=\\\" slash=\\\\ newline=\\n\"}", encoded)
        assertFalse(encoded.contains("newline=\n"))
    }

    @Test
    fun `encode rejects non finite floating point values`() {
        assertEquals(
            "{\"nan\":null,\"infinity\":null}",
            DiagnosticJson.encode(linkedMapOf("nan" to Float.NaN, "infinity" to Double.POSITIVE_INFINITY)),
        )
    }

    @Test
    fun `safe text normalizes controls and limits length`() {
        val value = SafeText.text("  track\nname\u0000" + "x".repeat(600))

        assertTrue(value!!.startsWith("track name x"))
        assertEquals(512, value.length)
    }

    @Test
    fun `absolute paths and local URIs are redacted`() {
        assertEquals("[redacted-path]", SafeText.text("/storage/emulated/0/Music/private.mp3"))
        assertEquals("[redacted-path]", SafeText.mediaIdentifier("file:///storage/music/song.mp3"))
        assertEquals("[redacted-content-uri]", SafeText.mediaIdentifier("content://media/audio/42"))
    }

    @Test
    fun `Spotify identifiers are retained`() {
        assertEquals(
            "spotify:track:4uLU6hMCjMI75M1A2tKUQC",
            SafeText.mediaIdentifier("spotify:track:4uLU6hMCjMI75M1A2tKUQC"),
        )
    }

    @Test
    fun `encode supports nested export objects and arrays`() {
        val encoded = DiagnosticJson.encode(
            linkedMapOf(
                "platform" to "android",
                "morbify" to linkedMapOf("record_id" to "record-1", "partial" to false),
                "markers" to listOf(1, null, "end"),
            ),
        )

        assertEquals(
            "{\"platform\":\"android\",\"morbify\":{\"record_id\":\"record-1\",\"partial\":false},\"markers\":[1,null,\"end\"]}",
            encoded,
        )
    }
}
