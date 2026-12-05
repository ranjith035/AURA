package com.aura.mobile.core.domain.agent

import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Deterministic offline date/time parser for reminder creation and scheduling.
 */
object DateTimeParser {

    private val inMinutesRegex = Regex("""\bin\s+(\d+)\s*(min|mins|minute|minutes)\b""", RegexOption.IGNORE_CASE)
    private val inHoursRegex = Regex("""\bin\s+(\d+)\s*(hr|hrs|hour|hours)\b""", RegexOption.IGNORE_CASE)
    private val inDaysRegex = Regex("""\bin\s+(\d+)\s*(day|days)\b""", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)

    fun parse(
        input: String,
        now: Instant = Clock.System.now(),
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): Instant? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        // 1. Try ISO-8601 Instant directly
        runCatching { Instant.parse(trimmed) }.getOrNull()?.let { return it }

        // 2. Try relative durations: "in 15 minutes", "in 2 hours", "in 3 days"
        inMinutesRegex.find(trimmed)?.let { match ->
            val mins = match.groupValues[1].toLongOrNull() ?: return null
            return now + mins.minutes
        }
        inHoursRegex.find(trimmed)?.let { match ->
            val hrs = match.groupValues[1].toLongOrNull() ?: return null
            return now + hrs.hours
        }
        inDaysRegex.find(trimmed)?.let { match ->
            val days = match.groupValues[1].toLongOrNull() ?: return null
            return now + days.days
        }

        // 3. Try "tomorrow [at HH:mm am/pm]" or "today [at HH:mm am/pm]"
        val lower = trimmed.lowercase()
        val localNow = now.toLocalDateTime(timeZone)
        val baseDate = when {
            "tomorrow" in lower -> localNow.date.plus(1, DateTimeUnit.DAY)
            "today" in lower -> localNow.date
            else -> null
        }

        val timeMatch = timeRegex.find(lower.replace("tomorrow", "").replace("today", ""))
        if (baseDate != null) {
            val time = extractTime(timeMatch) ?: LocalTime(9, 0)
            return LocalDateTime(baseDate, time).toInstant(timeZone)
        }

        // 4. Bare time like "at 5:30 pm" or "17:30" -> today if in future, else tomorrow
        if (timeMatch != null && (lower.contains("am") || lower.contains("pm") || lower.contains(":"))) {
            val time = extractTime(timeMatch) ?: return null
            val candidateToday = LocalDateTime(localNow.date, time).toInstant(timeZone)
            return if (candidateToday > now) {
                candidateToday
            } else {
                LocalDateTime(localNow.date.plus(1, DateTimeUnit.DAY), time).toInstant(timeZone)
            }
        }

        return null
    }

    private fun extractTime(match: MatchResult?): LocalTime? {
        match ?: return null
        val rawHour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val meridiem = match.groupValues[3].lowercase()

        if (minute !in 0..59) return null
        val hour = when {
            meridiem == "pm" && rawHour in 1..11 -> rawHour + 12
            meridiem == "am" && rawHour == 12 -> 0
            meridiem.isEmpty() && rawHour in 0..23 -> rawHour
            meridiem == "am" && rawHour in 1..11 -> rawHour
            meridiem == "pm" && rawHour == 12 -> 12
            else -> return null
        }
        return LocalTime(hour, minute)
    }
}
