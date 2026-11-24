package com.eventradar.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Converts US market times (New York) into the phone's own time zone, so the app can say
 * "Wed 02:30" instead of "4:00 PM ET". Follows the phone's zone setting and daylight saving.
 */
object MarketTime {
    val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
    private val dayTime = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH)
    private val timeOnly = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    fun toLocal(ny: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime =
        ny.atZone(NEW_YORK).withZoneSameInstant(zone)

    /** e.g. "Wed 02:30" */
    fun local(ny: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): String = toLocal(ny, zone).format(dayTime)

    /** When results usually come out, in phone time: "~Wed 02:30" (after close) or "before Tue 20:00". */
    fun releaseText(date: LocalDate, timing: Timing, zone: ZoneId = ZoneId.systemDefault()): String? = when (timing) {
        Timing.AFTER_CLOSE -> "~" + local(date.atTime(16, 0), zone)
        Timing.BEFORE_OPEN -> "before " + local(date.atTime(9, 30), zone)
        Timing.UNKNOWN -> null
    }

    /** Regular US trading hours of [day] in phone time: "Tue 15:30–22:00" or "Wed 20:00 – Thu 02:30". */
    fun sessionText(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val open = toLocal(day.atTime(9, 30), zone)
        val close = toLocal(day.atTime(16, 0), zone)
        return if (open.toLocalDate() == close.toLocalDate()) "${open.format(dayTime)}–${close.format(timeOnly)}"
        else "${open.format(dayTime)} – ${close.format(dayTime)}"
    }

    /** When the app scores the result (16:30 New York) in phone time. */
    fun scoredText(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String = local(day.atTime(16, 30), zone)
}
