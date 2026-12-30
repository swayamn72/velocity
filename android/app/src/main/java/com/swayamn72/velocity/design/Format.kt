package com.swayamn72.velocity.design

import android.text.format.DateFormat
import android.text.format.DateUtils
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

private val countriesWithMiles = setOf("US", "GB", "LR", "MM")

/** Metres, written in the rider's own units, such as "84 km". */
fun Int.asDistance(locale: Locale = Locale.getDefault()): String {
    val number = NumberFormat.getIntegerInstance(locale)
    val usesMiles = locale.country in countriesWithMiles
    val large = this / if (usesMiles) 1609.344 else 1000.0
    // Riders want to know whether it is 1.1 or 1.9 km, but not 128.4.
    if (large < 9.95) number.maximumFractionDigits = 1
    return when {
        large >= 1 || this == 0 -> number.format(large) + if (usesMiles) " mi" else " km"
        usesMiles -> number.format((this / 0.9144).roundToInt()) + " yd"
        else -> number.format(this) + " m"
    }
}

/** Metres per second, written in the rider's own units, such as "30 km/h". */
fun Double.asSpeed(locale: Locale = Locale.getDefault()): String =
    if (locale.country in countriesWithMiles) "${(this * 3600 / 1609.344).roundToInt()} mph"
    else "${(this * 3.6).roundToInt()} km/h"

/** Such as "1,284" in the way the rider's country writes it. */
fun Int.asNumber(): String = NumberFormat.getIntegerInstance().format(this)

/** Such as "2 hr 15 min". */
fun Duration.asRideTime(): String {
    val hours = toHours()
    val minutes = toMinutes() % 60
    return when {
        hours == 0L -> "$minutes min"
        minutes == 0L -> "$hours hr"
        else -> "$hours hr $minutes min"
    }
}

/** A date with these parts, such as "EEEdMMM", in the order the rider's country uses. */
fun Instant.format(parts: String, zone: ZoneId = ZoneId.systemDefault()): String {
    val locale = Locale.getDefault()
    val pattern = DateFormat.getBestDateTimePattern(locale, parts)
    return DateTimeFormatter.ofPattern(pattern, locale).format(atZone(zone))
}

/** The same for a day without a time. */
fun LocalDate.format(parts: String): String {
    val locale = Locale.getDefault()
    val pattern = DateFormat.getBestDateTimePattern(locale, parts)
    return DateTimeFormatter.ofPattern(pattern, locale).format(this)
}

/** Such as "6:00 am". */
fun Instant.asTime(): String = format("jmm")

/** The way riders say it, such as "Tomorrow, 6:00 am" or "Sun 6:00 am, in 4 days". */
fun Instant.asRideDate(now: Instant = Instant.now()): String {
    val zone = ZoneId.systemDefault()
    val days = ChronoUnit.DAYS.between(
        now.atZone(zone).toLocalDate(), atZone(zone).toLocalDate(),
    )
    return when (days) {
        -1L -> "Yesterday"
        0L -> "Today, ${asTime()}"
        1L -> "Tomorrow, ${asTime()}"
        in 2L..6L -> "${format("EEE")} ${asTime()}, in $days days"
        in 7L..Long.MAX_VALUE -> "${format("EEEdMMM")}, ${asTime()}"
        else -> format("dMMMy")
    }
}

/** With a large letter at the start. */
fun String.asSentence(): String = replaceFirstChar { it.titlecase() }

/** Such as "5 minutes ago" or "Yesterday". */
fun Instant.asAgo(now: Instant = Instant.now()): String {
    if (Duration.between(this, now) < Duration.ofMinutes(1)) return "Just now"
    return DateUtils.getRelativeTimeSpanString(
        toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS,
    ).toString()
}
