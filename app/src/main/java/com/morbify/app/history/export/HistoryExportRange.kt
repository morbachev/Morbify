package com.morbify.app.history.export

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class HistoryExportRange(
    val startInclusiveUtcMs: Long?,
    val endExclusiveUtcMs: Long?,
    val fileStem: String,
    val label: String,
) {
    companion object {
        private val TOKYO = ZoneId.of("Asia/Tokyo")
        private val BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE

        fun all(): HistoryExportRange = HistoryExportRange(null, null, "Morbify_All", "全期間")

        fun thisMonth(today: LocalDate = LocalDate.now(TOKYO)): HistoryExportRange {
            val start = today.withDayOfMonth(1)
            return month(start, "今月")
        }

        fun lastMonth(today: LocalDate = LocalDate.now(TOKYO)): HistoryExportRange =
            month(today.withDayOfMonth(1).minusMonths(1), "先月")

        fun thisYear(today: LocalDate = LocalDate.now(TOKYO)): HistoryExportRange = year(today.year, "今年")

        fun lastYear(today: LocalDate = LocalDate.now(TOKYO)): HistoryExportRange = year(today.year - 1, "昨年")

        fun custom(start: LocalDate, endInclusive: LocalDate): HistoryExportRange {
            require(!endInclusive.isBefore(start)) { "終了日は開始日以降にしてください" }
            return between(
                start = start,
                endInclusive = endInclusive,
                fileStem = "Morbify_${BASIC_DATE.format(start)}_${BASIC_DATE.format(endInclusive)}",
                label = "${start}〜${endInclusive}",
            )
        }

        private fun month(start: LocalDate, label: String): HistoryExportRange = between(
            start = start,
            endInclusive = start.plusMonths(1).minusDays(1),
            fileStem = "Morbify_${start.year}%02d".format(start.monthValue),
            label = label,
        )

        private fun year(year: Int, label: String): HistoryExportRange = between(
            start = LocalDate.of(year, 1, 1),
            endInclusive = LocalDate.of(year, 12, 31),
            fileStem = "Morbify_$year",
            label = label,
        )

        private fun between(
            start: LocalDate,
            endInclusive: LocalDate,
            fileStem: String,
            label: String,
        ): HistoryExportRange = HistoryExportRange(
            startInclusiveUtcMs = start.atStartOfDay(TOKYO).toInstant().toEpochMilli(),
            endExclusiveUtcMs = endInclusive.plusDays(1).atStartOfDay(TOKYO).toInstant().toEpochMilli(),
            fileStem = fileStem,
            label = label,
        )
    }
}

data class HistoryExportResult(val file: File, val recordCount: Int)
