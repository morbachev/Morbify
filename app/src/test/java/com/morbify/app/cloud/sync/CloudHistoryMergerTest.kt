package com.morbify.app.cloud.sync

import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.domain.RecordingStatus
import com.morbify.app.history.domain.SyncState
import com.morbify.app.history.export.toMorbifyJsonObject
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CloudHistoryMergerTest {
    @Test
    fun `adds absent local records and produces deterministic order`() {
        val later = record(ID_B, "Later", "2026-12-05T02:00:00Z")
        val earlier = record(ID_A, "Earlier", "2026-12-05T01:00:00Z")

        val result = CloudHistoryMerger.merge("[]", listOf(later, earlier))
        val array = JSONArray(result.json)

        assertTrue(result.changed)
        assertEquals(setOf(ID_A, ID_B), result.synchronizedRecordIds)
        assertEquals(ID_A, array.getJSONObject(0).getJSONObject("morbify").getString("record_id"))
        assertEquals(ID_B, array.getJSONObject(1).getJSONObject("morbify").getString("record_id"))
    }

    @Test
    fun `matching UUID and content is idempotent`() {
        val local = record(ID_A, "Track", "2026-12-05T01:00:00Z")
        val remote = JSONArray().put(local.toMorbifyJsonObject()).toString()

        val result = CloudHistoryMerger.merge(remote, listOf(local))

        assertFalse(result.changed)
        assertEquals(setOf(ID_A), result.synchronizedRecordIds)
        assertTrue(result.conflictingRecordIds.isEmpty())
    }

    @Test
    fun `cloud-only records survive adding local history and the next merge is a no-op`() {
        val cloudOnly = record(ID_A, "Cloud only", "2026-12-05T01:00:00Z")
        val local = record(ID_B, "Local", "2026-12-05T02:00:00Z")
        val first = CloudHistoryMerger.merge(
            JSONArray().put(cloudOnly.toMorbifyJsonObject()).toString(),
            listOf(local),
        )

        val second = CloudHistoryMerger.merge(first.json, listOf(local))
        val ids = (0 until JSONArray(second.json).length()).map { index ->
            JSONArray(second.json).getJSONObject(index).getJSONObject("morbify").getString("record_id")
        }.toSet()

        assertEquals(setOf(ID_A, ID_B), ids)
        assertEquals(setOf(ID_B), first.addedRecordIds)
        assertFalse(second.changed)
        assertEquals(setOf(ID_B), second.matchedRecordIds)
    }

    @Test
    fun `same UUID with different content is retained as conflict and not overwritten`() {
        val remoteRecord = record(ID_A, "Cloud version", "2026-12-05T01:00:00Z")
        val localRecord = remoteRecord.copy(trackName = "Local version", syncState = SyncState.UNSYNCED)
        val remote = JSONArray().put(remoteRecord.toMorbifyJsonObject()).toString()

        val result = CloudHistoryMerger.merge(remote, listOf(localRecord))

        assertFalse(result.changed)
        assertTrue(result.synchronizedRecordIds.isEmpty())
        assertEquals(setOf(ID_A), result.conflictingRecordIds)
        assertEquals("Cloud version", JSONArray(result.json).getJSONObject(0).getString("master_metadata_track_name"))
    }

    @Test
    fun `duplicate UUID in cloud aborts safe merge`() {
        val item = record(ID_A, "Track", "2026-12-05T01:00:00Z").toMorbifyJsonObject()
        val duplicate = JSONArray().put(item).put(item).toString()

        assertThrows(CorruptCloudDataException::class.java) {
            CloudHistoryMerger.merge(duplicate, emptyList())
        }
    }

    @Test
    fun `invalid or partial cloud data aborts restore without returning records`() {
        assertThrows(CorruptCloudDataException::class.java) {
            CloudHistoryMerger.parseForRestore("not-json")
        }
        assertThrows(CorruptCloudDataException::class.java) {
            CloudHistoryMerger.parseForRestore("[{}]")
        }
    }

    @Test
    fun `restore parser preserves UUID and marks restored record synchronized`() {
        val original = record(ID_A, "Track", "2026-12-05T01:00:00Z")

        val restored = CloudHistoryMerger.parseForRestore(
            JSONArray().put(original.toMorbifyJsonObject()).toString(),
        ).single()

        assertEquals(ID_A, restored.recordId)
        assertEquals("Track", restored.trackName)
        assertEquals(SyncState.SYNCED, restored.syncState)
    }

    @Test
    fun `equivalent numeric representation and key order do not create conflict`() {
        val local = record(ID_A, "Track", "2026-12-05T01:00:00Z")
        val remoteObject = local.toMorbifyJsonObject()
        remoteObject.put("ms_played", 170000.0)
        remoteObject.getJSONObject("morbify").put("paused_ms", 5000.0)
        val remote = JSONArray().put(JSONObject(remoteObject.toString())).toString()

        val result = CloudHistoryMerger.merge(remote, listOf(local))

        assertFalse(result.changed)
        assertEquals(setOf(ID_A), result.matchedRecordIds)
        assertTrue(result.conflictingRecordIds.isEmpty())
    }

    @Test
    fun `unknown cloud field is preserved and reported as a conflict field`() {
        val remoteRecord = record(ID_A, "Track", "2026-12-05T01:00:00Z")
        val remoteObject = remoteRecord.toMorbifyJsonObject().put("future_extension", "preserve-me")
        val newLocal = record(ID_B, "New", "2026-12-05T02:00:00Z")

        val result = CloudHistoryMerger.merge(JSONArray().put(remoteObject).toString(), listOf(remoteRecord, newLocal))
        val output = JSONArray(result.json)
        val preserved = (0 until output.length())
            .map(output::getJSONObject)
            .first { it.getJSONObject("morbify").getString("record_id") == ID_A }

        assertEquals(setOf(ID_A), result.conflictingRecordIds)
        assertTrue("top.future_extension" in result.conflictFieldNames)
        assertEquals("preserve-me", preserved.getString("future_extension"))
        assertEquals(setOf(ID_B), result.addedRecordIds)
    }

    @Test
    fun `sync and restore apply the same required schema validation`() {
        val invalid = JSONObject()
            .put("ms_played", 1)
            .put("morbify", JSONObject().put("record_id", ID_A))
        val json = JSONArray().put(invalid).toString()

        assertThrows(CorruptCloudDataException::class.java) {
            CloudHistoryMerger.merge(json, emptyList())
        }
        assertThrows(CorruptCloudDataException::class.java) {
            CloudHistoryMerger.parseForRestore(json)
        }
    }

    @Test
    fun `complete month comparison checks content rather than byte size`() {
        val first = record(ID_A, "Track A", "2026-12-05T01:00:00Z")
        val second = first.copy(trackName = "Track B")
        val left = JSONArray().put(first.toMorbifyJsonObject()).toString()
        val right = JSONArray().put(second.toMorbifyJsonObject()).toString()

        assertFalse(CloudHistoryMerger.sameDocument(left, right))
        assertTrue(CloudHistoryMerger.sameDocument(left, JSONArray(left).toString(2)))
    }

    private fun record(id: String, title: String, endedAt: String): PlaybackRecordEntity {
        val end = Instant.parse(endedAt).toEpochMilli()
        return PlaybackRecordEntity(
            recordId = id,
            startedAtUtcMs = end - 180_000L,
            endedAtUtcMs = end,
            lastObservedAtUtcMs = end,
            trackName = title,
            artistName = "Artist",
            albumName = "Album",
            albumArtistName = "Artist",
            spotifyTrackUri = "spotify:track:test",
            durationMs = 180_000L,
            msPlayed = 170_000L,
            pauseCount = 1,
            pausedMs = 5_000L,
            seekCount = 0,
            startPositionMs = 0L,
            endPositionMs = 175_000L,
            isLocalFile = false,
            playbackType = "local_device",
            airplaneModeAtStart = false,
            recordingStatus = RecordingStatus.COMPLETE,
            boundaryReason = "track_changed",
            syncState = SyncState.UNSYNCED,
        )
    }

    companion object {
        private const val ID_A = "11111111-1111-4111-8111-111111111111"
        private const val ID_B = "22222222-2222-4222-8222-222222222222"
    }
}
