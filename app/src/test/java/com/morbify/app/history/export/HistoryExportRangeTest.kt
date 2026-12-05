package com.morbify.app.history.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class HistoryExportRangeTest {
    @Test
    fun `this month uses inclusive Tokyo date range and stable file stem`() {
        val range = HistoryExportRange.thisMonth(LocalDate.of(2026, 12, 5))

        assertEquals(Instant.parse("2026-11-30T15:00:00Z").toEpochMilli(), range.startInclusiveUtcMs)
        assertEquals(Instant.parse("2026-12-31T15:00:00Z").toEpochMilli(), range.endExclusiveUtcMs)
        assertEquals("Morbify_202612", range.fileStem)
    }

    @Test
    fun `custom range includes the complete end day`() {
        val range = HistoryExportRange.custom(
            LocalDate.of(2026, 1, 31),
            LocalDate.of(2026, 2, 1),
        )

        assertEquals(Instant.parse("2026-01-30T15:00:00Z").toEpochMilli(), range.startInclusiveUtcMs)
        assertEquals(Instant.parse("2026-02-01T15:00:00Z").toEpochMilli(), range.endExclusiveUtcMs)
        assertEquals("Morbify_20260131_20260201", range.fileStem)
    }

    @Test
    fun `custom range rejects reversed dates`() {
        assertThrows(IllegalArgumentException::class.java) {
            HistoryExportRange.custom(LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 4))
        }
    }
}
