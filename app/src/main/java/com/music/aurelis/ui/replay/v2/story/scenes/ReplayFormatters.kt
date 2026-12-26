// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.replay.v2.story.scenes

import android.content.Context
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplayPeriod
import com.music.aurelis.ui.replay.v2.data.Coverage
import com.music.aurelis.ui.replay.v2.intelligence.ReplayArchetypeKey
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Locale-aware formatters shared by Stories, Dashboard, and Export (never Locale.US). */
object ReplayFormatters {

    fun formatDuration(context: Context, ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L)) / 1_000L
        if (totalSeconds < 60L) {
            return context.getString(R.string.replay_v2_duration_seconds, totalSeconds.toInt())
        }
        val totalMinutes = totalSeconds / 60L
        val hours = totalMinutes / 60L
        val remMinutes = totalMinutes % 60L
        return if (hours > 0L) {
            if (remMinutes > 0L) {
                context.getString(R.string.replay_v2_duration_hours_minutes, hours.toInt(), remMinutes.toInt())
            } else {
                context.getString(R.string.replay_v2_duration_hours, hours.toInt())
            }
        } else {
            context.getString(R.string.replay_v2_duration_minutes, totalMinutes.toInt())
        }
    }

    fun formatCount(value: Long, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(value.coerceAtLeast(0L))

    fun formatPeriodLabel(context: Context, period: ReplayPeriod): String = when (period) {
        ReplayPeriod.TODAY -> context.getString(R.string.replay_v2_period_today)
        ReplayPeriod.THIS_WEEK -> context.getString(R.string.replay_v2_period_week)
        ReplayPeriod.THIS_MONTH -> context.getString(R.string.replay_v2_period_month)
        ReplayPeriod.THIS_YEAR -> context.getString(R.string.replay_v2_period_year)
        ReplayPeriod.ALL_TIME -> context.getString(R.string.replay_v2_period_all_time)
    }

    fun formatShortDate(date: LocalDate, locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date)

    fun formatHourOfDay(hour: Int, locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofPattern("HH:mm", locale).format(LocalTime.of(hour.coerceIn(0, 23), 0))

    fun formatCoverageBadge(context: Context, coverage: Coverage): String = when (coverage) {
        Coverage.COMPLETE -> context.getString(R.string.replay_v2_coverage_complete)
        Coverage.PARTIAL -> context.getString(R.string.replay_v2_coverage_partial)
        Coverage.UNAVAILABLE -> context.getString(R.string.replay_v2_coverage_unavailable)
    }

    fun formatArchetype(context: Context, key: ReplayArchetypeKey): String = when (key) {
        ReplayArchetypeKey.NOCTURNAL_CURATOR -> context.getString(R.string.replay_v2_archetype_nocturnal)
        ReplayArchetypeKey.MORNING_LISTENER -> context.getString(R.string.replay_v2_archetype_morning)
        ReplayArchetypeKey.FOCUSED_REPEATER -> context.getString(R.string.replay_v2_archetype_repeater)
        ReplayArchetypeKey.WIDE_EXPLORER -> context.getString(R.string.replay_v2_archetype_explorer)
        ReplayArchetypeKey.DEVOTED_FAN -> context.getString(R.string.replay_v2_archetype_devoted)
        ReplayArchetypeKey.STEADY_RITUAL -> context.getString(R.string.replay_v2_archetype_ritual)
        ReplayArchetypeKey.DISCOVERY_SEEKER -> context.getString(R.string.replay_v2_archetype_discovery)
        ReplayArchetypeKey.LOCAL_ARCHIVIST -> context.getString(R.string.replay_v2_archetype_local)
        ReplayArchetypeKey.STREAMING_VOYAGER -> context.getString(R.string.replay_v2_archetype_streaming)
        ReplayArchetypeKey.HYBRID_COLLECTOR -> context.getString(R.string.replay_v2_archetype_hybrid)
        ReplayArchetypeKey.ALBUM_DEVOTEE -> context.getString(R.string.replay_v2_archetype_album)
        ReplayArchetypeKey.BALANCED_LISTENER -> context.getString(R.string.replay_v2_archetype_balanced)
    }
}
