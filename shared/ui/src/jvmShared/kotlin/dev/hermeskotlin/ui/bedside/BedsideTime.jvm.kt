package dev.hermeskotlin.ui.bedside

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

actual fun bedsideTime(epochMillis: Long): BedsideTime {
    val local = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    val locale = Locale.getDefault()
    return BedsideTime(
        hour = local.hour,
        clock = local.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)),
        date = local.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)),
    )
}
