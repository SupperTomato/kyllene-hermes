package dev.hermeskotlin.ui.sessions

import java.time.Instant
import java.time.ZoneId

internal actual fun ops4HourLabel(epochSeconds: Double, minutes: Boolean): String {
    val local = Instant.ofEpochMilli((epochSeconds * 1000).toLong()).atZone(ZoneId.systemDefault())
    val h = local.hour.toString().padStart(2, '0')
    val m = if (minutes) local.minute.toString().padStart(2, '0') else "00"
    return "$h:$m"
}
