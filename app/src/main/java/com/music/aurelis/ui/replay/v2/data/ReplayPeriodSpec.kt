// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.data

import com.music.aurelis.data.stats.DataCoverage
import com.music.aurelis.data.stats.PeriodComparison
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.data.stats.comparePeriodTotals
import com.music.aurelis.data.stats.computeEffectiveWindow
import com.music.aurelis.data.stats.computePreviousEquivalentWindow
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Immutable query specifying which Replay window to compute. */
data class ReplayQuery(
    val period: ReplayPeriod,
    val anchor: LocalDate,
    val zone: ZoneId,
    val targetMonth: YearMonth? = null,
    val targetYear: Int? = null,
)

/** Inclusive calendar range; [start] is null only for unbounded ALL_TIME without history. */
data class ReplayRange(
    val start: LocalDate?,
    val endInclusive: LocalDate,
)

/** Calendar windowing, month-overlap, continuity-key, and comparison helpers for Replay v2. */
object ReplayPeriodSpec {

    val ALL_PERIODS: List<ReplayPeriod> = listOf(
        ReplayPeriod.TODAY,
        ReplayPeriod.THIS_WEEK,
        ReplayPeriod.THIS_MONTH,
        ReplayPeriod.THIS_YEAR,
        ReplayPeriod.ALL_TIME,
    )

    fun effectiveRange(query: ReplayQuery, earliestDate: LocalDate? = null): ReplayRange {
        val window = computeEffectiveWindow(
            period = query.period,
            today = query.anchor,
            targetMonth = query.targetMonth,
            targetYear = query.targetYear,
            earliestDate = earliestDate,
        )
        return ReplayRange(start = window.start, endInclusive = window.endInclusive)
    }

    fun previousRange(query: ReplayQuery): ReplayRange? {
        val window = computePreviousEquivalentWindow(
            period = query.period,
            today = query.anchor,
            targetMonth = query.targetMonth,
            targetYear = query.targetYear,
        ) ?: return null
        return ReplayRange(start = window.start, endInclusive = window.endInclusive)
    }

    /** True when the current period must be filtered strictly by day-level sub-buckets. */
    fun usesDayFiltering(query: ReplayQuery): Boolean =
        query.period == ReplayPeriod.TODAY || query.period == ReplayPeriod.THIS_WEEK

    /**
     * True when comparing against [previous] requires day-level filtering rather than full-month
     * sums (day/week windows, or same-phase partial month/year comparison ending before month-end).
     */
    fun previousUsesPartialMonthFilter(query: ReplayQuery, previous: ReplayRange): Boolean {
        if (query.period == ReplayPeriod.TODAY || query.period == ReplayPeriod.THIS_WEEK) return true
        val prevEndMonth = YearMonth.from(previous.endInclusive)
        return previous.endInclusive < prevEndMonth.atEndOfMonth()
    }

    /** Returns every month in [availableMonths] whose calendar days overlap [range]. */
    fun monthsOverlapping(range: ReplayRange, availableMonths: List<YearMonth>): Set<YearMonth> {
        if (availableMonths.isEmpty()) return emptySet()
        val startBound = range.start
        val result = LinkedHashSet<YearMonth>()
        for (ym in availableMonths) {
            val monthStart = ym.atDay(1)
            val monthEnd = ym.atEndOfMonth()
            val afterStart = startBound == null || !monthEnd.isBefore(startBound)
            val beforeEnd = !monthStart.isAfter(range.endInclusive)
            if (afterStart && beforeEnd) {
                result += ym
            }
        }
        return result
    }

    /** Stable period key identifying the exact calendar slice represented by [query]. */
    fun periodKey(query: ReplayQuery): String = when (query.period) {
        ReplayPeriod.TODAY -> "TODAY:${query.anchor}"
        ReplayPeriod.THIS_WEEK -> {
            val range = effectiveRange(query)
            "THIS_WEEK:${range.start}..${range.endInclusive}"
        }
        ReplayPeriod.THIS_MONTH -> {
            val ym = query.targetMonth ?: YearMonth.from(query.anchor)
            "THIS_MONTH:$ym"
        }
        ReplayPeriod.THIS_YEAR -> {
            val yr = query.targetYear ?: query.anchor.year
            "THIS_YEAR:$yr"
        }
        ReplayPeriod.ALL_TIME -> "ALL_TIME"
    }

    /**
     * Continuity bucket key allowing independent saved scene pointers per logical period
     * (and per explicitly selected historical month/year).
     */
    fun continuityKey(query: ReplayQuery): String = when (query.period) {
        ReplayPeriod.TODAY -> "TODAY"
        ReplayPeriod.THIS_WEEK -> "THIS_WEEK"
        ReplayPeriod.THIS_MONTH -> {
            val ym = query.targetMonth
            if (ym == null || ym == YearMonth.from(query.anchor)) "THIS_MONTH" else "THIS_MONTH:$ym"
        }
        ReplayPeriod.THIS_YEAR -> {
            val yr = query.targetYear
            if (yr == null || yr == query.anchor.year) "THIS_YEAR" else "THIS_YEAR:$yr"
        }
        ReplayPeriod.ALL_TIME -> "ALL_TIME"
    }

    fun compare(
        query: ReplayQuery,
        currentMs: Long?,
        currentCoverage: Coverage,
        previousMs: Long?,
        previousCoverage: Coverage,
        earliestDate: LocalDate? = null,
        earliestRetainedMonth: YearMonth? = null,
        reachedRetentionLimit: Boolean = false,
    ): PeriodComparison = comparePeriodTotals(
        period = query.period,
        today = query.anchor,
        currentMs = currentMs,
        currentCoverage = currentCoverage.toDataCoverage(),
        previousMs = previousMs,
        previousCoverage = previousCoverage.toDataCoverage(),
        targetMonth = query.targetMonth,
        targetYear = query.targetYear,
        earliestDate = earliestDate,
        earliestRetainedMonth = earliestRetainedMonth,
        reachedRetentionLimit = reachedRetentionLimit,
    )

    private fun Coverage.toDataCoverage(): DataCoverage = when (this) {
        Coverage.COMPLETE -> DataCoverage.COMPLETE
        Coverage.PARTIAL -> DataCoverage.PARTIAL
        Coverage.UNAVAILABLE -> DataCoverage.UNAVAILABLE
    }
}
