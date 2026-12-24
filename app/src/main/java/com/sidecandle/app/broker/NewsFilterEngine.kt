package com.sidecandle.app.broker

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

enum class NewsImpact {
    HIGH
}

data class MacroNewsEvent(
    val id: String,
    val title: String,
    val shortCode: String,
    val currency: String = "USD",
    val impact: NewsImpact = NewsImpact.HIGH,
    val eventTimeUtcMs: Long
)

data class NewsFilterState(
    val enabled: Boolean = true,
    val bufferMinutes: Int = 15,
    val isPausedForNews: Boolean = false,
    val activeEvent: MacroNewsEvent? = null,
    val nextEvent: MacroNewsEvent? = null,
    val minutesUntilNext: Long = Long.MAX_VALUE,
    val upcomingEvents: List<MacroNewsEvent> = emptyList()
) {
    val statusBadgeText: String
        get() = when {
            !enabled -> "OFF"
            isPausedForNews && activeEvent != null -> "PAUSED · ${activeEvent.shortCode}"
            nextEvent != null && minutesUntilNext in 0..1440 -> {
                val hrs = minutesUntilNext / 60
                val mins = minutesUntilNext % 60
                if (hrs > 0) "NEXT ${hrs}h ${mins}m" else "NEXT ${mins}m"
            }
            else -> "CLEAR"
        }

    val summarySubtitle: String
        get() = when {
            !enabled -> "Paused entries off · CPI, NFP & FOMC ignored"
            isPausedForNews && activeEvent != null -> {
                val delta = (activeEvent.eventTimeUtcMs - System.currentTimeMillis()) / 60_000L
                val whenLabel = if (delta >= 0) "in ${delta}m" else "${abs(delta)}m ago"
                "Auto-paused for ${activeEvent.title} ($whenLabel) · ±${bufferMinutes}m guard"
            }
            nextEvent != null -> {
                val hrs = minutesUntilNext / 60
                val mins = minutesUntilNext % 60
                val eta = when {
                    hrs >= 48 -> "in ${hrs / 24}d ${hrs % 24}h"
                    hrs > 0 -> "in ${hrs}h ${mins}m"
                    else -> "in ${mins.coerceAtLeast(1)}m"
                }
                "Next: ${nextEvent.shortCode} $eta · ±${bufferMinutes}m buffer"
            }
            else -> "No high-impact USD news nearby"
        }
}

/**
 * Deterministic, offline-capable high-impact macro economic calendar schedule
 * covering recurring US NFP (first Friday), CPI (mid-month Tue/Wed), and FOMC
 * rate decision windows (8 scheduled UTC releases per year).
 */
object NewsFilterEngine {

    private val FOMC_DATES_BY_MONTH = listOf(
        Month.JANUARY to 28,
        Month.MARCH to 18,
        Month.MAY to 6,
        Month.JUNE to 17,
        Month.JULY to 29,
        Month.SEPTEMBER to 16,
        Month.OCTOBER to 28,
        Month.DECEMBER to 9
    )

    fun evaluate(
        nowEpochMs: Long,
        enabled: Boolean,
        bufferMinutes: Int
    ): NewsFilterState {
        val safeBufferMin = bufferMinutes.coerceIn(5, 60)
        val bufferMs = safeBufferMin * 60_000L
        val events = generateUpcomingEvents(nowEpochMs, lookAheadDays = 75)

        val activeEvent = if (enabled) {
            events.firstOrNull { ev ->
                nowEpochMs in (ev.eventTimeUtcMs - bufferMs)..(ev.eventTimeUtcMs + bufferMs)
            }
        } else {
            null
        }

        val nextEvent = events.firstOrNull { it.eventTimeUtcMs >= nowEpochMs - bufferMs }
            ?: events.firstOrNull()
        val minutesUntil = nextEvent?.let {
            ((it.eventTimeUtcMs - nowEpochMs) / 60_000L).coerceAtLeast(0L)
        } ?: Long.MAX_VALUE

        return NewsFilterState(
            enabled = enabled,
            bufferMinutes = safeBufferMin,
            isPausedForNews = enabled && activeEvent != null,
            activeEvent = activeEvent,
            nextEvent = nextEvent,
            minutesUntilNext = minutesUntil,
            upcomingEvents = events.filter { it.eventTimeUtcMs >= nowEpochMs - bufferMs }.take(8)
        )
    }

    /**
     * Generates recurring USD CPI, NFP, and FOMC events around [nowEpochMs].
     * Uses US Daylight Saving Time approximation (Mar–Nov: 12:30/18:00 UTC, else 13:30/19:00 UTC).
     */
    fun generateUpcomingEvents(
        nowEpochMs: Long,
        lookAheadDays: Int = 75
    ): List<MacroNewsEvent> {
        val nowDate = Instant.ofEpochMilli(nowEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
        val startMonth = nowDate.withDayOfMonth(1).minusMonths(1)
        val endDate = nowDate.plusDays(lookAheadDays.toLong())
        val out = mutableListOf<MacroNewsEvent>()

        var cursor = startMonth
        while (!cursor.isAfter(endDate.withDayOfMonth(1).plusMonths(1))) {
            val year = cursor.year
            val month = cursor.month
            val isDst = isUsDstMonth(month)
            val morningHour = if (isDst) 12 else 13
            val fomcHour = if (isDst) 18 else 19

            // 1. Non-Farm Payrolls (first Friday of every month at 08:30 ET)
            val nfpDate = cursor.with(TemporalAdjusters.firstInMonth(DayOfWeek.FRIDAY))
            out.add(
                MacroNewsEvent(
                    id = "NFP_${nfpDate}",
                    title = "US Non-Farm Payrolls (NFP)",
                    shortCode = "NFP",
                    eventTimeUtcMs = toUtcEpochMs(nfpDate, morningHour, 30)
                )
            )

            // 2. Consumer Price Index (second Wednesday / mid-month around the 12th at 08:30 ET)
            val cpiBase = cursor.withDayOfMonth(12)
            val cpiDate = adjustToWeekday(cpiBase)
            out.add(
                MacroNewsEvent(
                    id = "CPI_${cpiDate}",
                    title = "US CPI Inflation Release",
                    shortCode = "CPI",
                    eventTimeUtcMs = toUtcEpochMs(cpiDate, morningHour, 30)
                )
            )

            // 3. FOMC Rate Decision (8 recurring meetings per year at 14:00 ET)
            val fomcDay = FOMC_DATES_BY_MONTH.firstOrNull { it.first == month }?.second
            if (fomcDay != null) {
                val fomcBase = LocalDate.of(year, month, fomcDay.coerceAtMost(cursor.lengthOfMonth()))
                val fomcDate = fomcBase.with(TemporalAdjusters.previousOrSame(DayOfWeek.WEDNESDAY))
                out.add(
                    MacroNewsEvent(
                        id = "FOMC_${fomcDate}",
                        title = "FOMC Rate Decision",
                        shortCode = "FOMC",
                        eventTimeUtcMs = toUtcEpochMs(fomcDate, fomcHour, 0)
                    )
                )
            }

            cursor = cursor.plusMonths(1)
        }

        return out.distinctBy { it.id }.sortedBy { it.eventTimeUtcMs }
    }

    private fun isUsDstMonth(month: Month): Boolean {
        return month.value in 3..10
    }

    private fun adjustToWeekday(date: LocalDate): LocalDate = when (date.dayOfWeek) {
        DayOfWeek.SATURDAY -> date.plusDays(2)
        DayOfWeek.SUNDAY -> date.plusDays(1)
        else -> date
    }

    private fun toUtcEpochMs(date: LocalDate, hour: Int, minute: Int): Long {
        return LocalDateTime.of(date.year, date.month, date.dayOfMonth, hour, minute)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    }

    fun formatUtcEventTime(epochMs: Long): String {
        val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC)
        val monthShort = dt.month.name.take(3).lowercase(Locale.US)
            .replaceFirstChar { it.titlecase(Locale.US) }
        return String.format(
            Locale.US,
            "%s %02d · %02d:%02d UTC",
            monthShort,
            dt.dayOfMonth,
            dt.hour,
            dt.minute
        )
    }
}
