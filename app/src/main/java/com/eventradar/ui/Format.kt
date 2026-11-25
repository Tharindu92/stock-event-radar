package com.eventradar.ui

import com.eventradar.data.RadarItem
import com.eventradar.data.Timing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

fun dayText(date: LocalDate): String = date.format(dayFormat)

fun relativeDay(days: Int): String = when (days) {
    0 -> "today"
    1 -> "tomorrow"
    -1 -> "yesterday"
    in Int.MIN_VALUE..-2 -> "${-days} days ago"
    else -> "in $days days"
}

/** e.g. "tomorrow after market close" */
fun whenText(item: RadarItem): String {
    val timing = when (item.event.timing) {
        Timing.BEFORE_OPEN -> "before open"
        Timing.AFTER_CLOSE -> "after close"
        Timing.UNKNOWN -> ""
    }
    val local = com.eventradar.data.MarketTime.releaseText(item.event.date, item.event.timing, exchange = item.event.exchange)?.let { "($it)" } ?: ""
    return listOf(relativeDay(item.daysUntil), timing, local).filter { it.isNotEmpty() }.joinToString(" ")
}
