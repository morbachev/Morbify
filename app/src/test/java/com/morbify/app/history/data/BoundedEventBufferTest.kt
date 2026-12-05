package com.morbify.app.history.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedEventBufferTest {
    @Test
    fun capacityIsBoundedAndProtectedBoundaryIsPreservedWhenPossible() {
        val buffer = BoundedEventBuffer<String>(
            capacity = 3,
            preserveWhenPossible = { it.startsWith("boundary") },
        )
        assertFalse(buffer.add("observation-1"))
        assertFalse(buffer.add("boundary-stop"))
        assertFalse(buffer.add("observation-2"))

        assertTrue(buffer.add("observation-3"))

        assertEquals(3, buffer.size())
        assertEquals("boundary-stop", buffer.removeFirstOrNull())
        assertEquals("observation-2", buffer.removeFirstOrNull())
        assertEquals("observation-3", buffer.removeFirstOrNull())
    }

    @Test
    fun persistenceRetryBackoffIsCappedAtFifteenMinutes() {
        var delay = PlaybackHistoryCollector.PERSISTENCE_RETRY_INITIAL_DELAY_MS
        repeat(32) {
            delay = PlaybackHistoryCollector.nextPersistenceRetryDelay(delay)
        }

        assertEquals(PlaybackHistoryCollector.PERSISTENCE_RETRY_MAX_DELAY_MS, delay)
    }

    @Test
    fun exactDuplicateAtTailCanBeCoalescedWithoutGrowingBuffer() {
        val buffer = BoundedEventBuffer<String>(
            capacity = 3,
            preserveWhenPossible = { false },
            coalesceWithLast = { previous, next -> previous == next },
        )

        assertFalse(buffer.add("same-observation"))
        assertFalse(buffer.add("same-observation"))

        assertEquals(1, buffer.size())
    }
}
