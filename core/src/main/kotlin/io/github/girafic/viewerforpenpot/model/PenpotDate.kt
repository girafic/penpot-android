package io.github.girafic.viewerforpenpot.model

import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/** Penpot's timestamps (ISO 8601, with or without fractions) and its relative dates. */
object PenpotDate {
    fun parse(string: String?): Instant? {
        if (string == null) return null
        return try {
            OffsetDateTime.parse(string).toInstant()
        } catch (_: DateTimeParseException) {
            runCatching { Instant.parse(string) }.getOrNull()
        }
    }

    /** Orders unparseable or missing timestamps last. */
    fun sortKey(string: String?): Instant = parse(string) ?: Instant.MIN

    /**
     * How far the server's clock may run ahead of the device's: a comment posted a moment
     * ago came back stamped a few milliseconds in the future and read "in 0 seconds".
     */
    const val CLOCK_SKEW_SECONDS = 60.0

    enum class Unit { SECOND, MINUTE, HOUR, DAY, MONTH, YEAR }

    /** A signed amount (negative = past) of one unit. */
    data class Relative(val value: Long, val unit: Unit)

    /**
     * Penpot's unit ladder for relative dates, as its web UI shows them: seconds → minutes →
     * hours → days → months → years, deliberately **without weeks** (a 26-day-old comment is
     * "26 days ago" there, never "3 weeks ago"). A date less than [CLOCK_SKEW_SECONDS] ahead
     * counts as past; further ahead it is a real future date (when a deleted file goes).
     */
    fun relative(date: Instant, now: Instant = Instant.now()): Relative {
        val interval = (date.toEpochMilli() - now.toEpochMilli()) / 1000.0
        val sign = if (interval < CLOCK_SKEW_SECONDS) -1 else 1
        val magnitude = abs(interval)
        val minute = 60.0
        val hour = 3600.0
        val day = 86_400.0
        val month = day * 30
        val year = day * 365
        fun rounded(value: Double) = sign * max(1L, value.roundToLong())
        return when {
            magnitude < minute -> Relative(rounded(magnitude), Unit.SECOND)
            magnitude < hour -> Relative(rounded(magnitude / minute), Unit.MINUTE)
            magnitude < day -> Relative(rounded(magnitude / hour), Unit.HOUR)
            magnitude < month -> Relative(rounded(magnitude / day), Unit.DAY)
            magnitude < year -> Relative(rounded(magnitude / month), Unit.MONTH)
            else -> Relative(rounded(magnitude / year), Unit.YEAR)
        }
    }
}
