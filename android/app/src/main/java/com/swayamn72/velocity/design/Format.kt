package com.swayamn72.velocity.design

import android.text.format.DateFormat
import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val countriesWithMiles = setOf("US", "GB", "LR", "MM")

/** Metres, written in the rider's own units, such as "84 km". */
fun Int.asDistance(locale: Locale = Locale.getDefault()): String {
    val number = NumberFormat.getIntegerInstance(locale)
    val usesMiles = locale.country in countriesWithMiles
    val large = this / if (usesMiles) 1609.344 else 1000.0
    return when {
        large >= 1 || this == 0 -> number.format(large.roundToInt()) + if (usesMiles) " mi" else " km"
        usesMiles -> number.format((this / 0.9144).roundToInt()) + " yd"
        else -> number.format(this) + " m"
    }
}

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

/** Such as "Sun, 10 Jan, 6:00 am", in the order the rider's country uses. */
fun Instant.asRideDate(zone: ZoneId = ZoneId.systemDefault()): String {
    val locale = Locale.getDefault()
    val pattern = DateFormat.getBestDateTimePattern(locale, "EEEdMMMjmm")
    return DateTimeFormatter.ofPattern(pattern, locale).format(atZone(zone))
}
