package io.github.girafic.viewerforpenpot.ui

import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.icu.util.ULocale
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import io.github.girafic.viewerforpenpot.model.PenpotDate
import java.util.Locale
import kotlin.math.abs

/**
 * A relative date as Penpot's web UI says it ("26 days ago"): Penpot's unit ladder without
 * weeks ([PenpotDate.relative]), in full words, in the app's language. Empty for no date.
 */
fun relativeDate(iso: String?, locale: Locale): String {
    val date = PenpotDate.parse(iso) ?: return ""
    return relativeDate(date, java.time.Instant.now(), locale)
}

/** The same for a moment the app took itself. */
fun relativeDate(date: java.time.Instant, now: java.time.Instant, locale: Locale): String {
    val relative = PenpotDate.relative(date, now)
    val formatter = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale))
    val unit = when (relative.unit) {
        PenpotDate.Unit.SECOND -> RelativeUnit.SECONDS
        PenpotDate.Unit.MINUTE -> RelativeUnit.MINUTES
        PenpotDate.Unit.HOUR -> RelativeUnit.HOURS
        PenpotDate.Unit.DAY -> RelativeUnit.DAYS
        PenpotDate.Unit.MONTH -> RelativeUnit.MONTHS
        PenpotDate.Unit.YEAR -> RelativeUnit.YEARS
    }
    val direction = if (relative.value < 0) Direction.LAST else Direction.NEXT
    return formatter.format(abs(relative.value).toDouble(), direction, unit)
}

/** [relativeDate] in the language the screen is in. */
@Composable
fun relativeDate(iso: String?): String = relativeDate(iso, LocalConfiguration.current.locales[0])
