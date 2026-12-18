package dev.hermeskotlin.ui.magpie

import androidx.compose.runtime.Composable
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.core.chat.compactCount
import dev.hermeskotlin.ui.chat.usd
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** [value] with [digits] decimals, without a locale: "3.14", "-0.50", "12". */
internal fun magpieFixed(value: Double, digits: Int = 1): String {
    if (value.isNaN() || value.isInfinite()) return "—"
    if (digits <= 0) return value.roundToLong().toString()
    val scale = 10.0.pow(digits)
    val scaled = (abs(value) * scale).roundToLong()
    val whole = scaled / scale.toLong()
    val part = (scaled % scale.toLong()).toString().padStart(digits, '0')
    val sign = if (value < 0 && scaled != 0L) "-" else ""
    return "$sign$whole.$part"
}

/** Dollars as the app writes them: "$0.42", "<$0.01"; from ten thousand, "$12.3K". */
internal fun magpieUsd(amount: Double?): String = when {
    amount == null || amount.isNaN() -> "—"
    abs(amount) >= 10_000 -> "$" + compactCount(amount.roundToLong())
    else -> usd(amount)
}

/** A count, compact past a thousand: "950", "12.4k", "3.1M", "20.9B". */
internal fun magpieCount(n: Long?): String = when {
    n == null -> "—"
    abs(n) >= 1_000_000_000 -> magpieFixed(n / 1_000_000_000.0, if (abs(n) >= 100_000_000_000) 0 else 1).removeSuffix(".0") + "B"
    else -> compactCount(n)
}

internal fun magpieCount(n: Int?): String = magpieCount(n?.toLong())

/** A share: 0.423 as "42%", with [digits] decimals when asked. */
internal fun magpiePercent(fraction: Double?, digits: Int = 0): String =
    if (fraction == null || fraction.isNaN()) "—" else magpieFixed(fraction * 100, digits) + "%"

/** A time span from milliseconds: "850 ms", "2.4 s", "3 min 5 s", "2 h 10 min", "3 d 4 h". */
internal fun magpieDuration(ms: Double?): String {
    if (ms == null || ms.isNaN() || ms < 0) return "—"
    val seconds = ms / 1000
    return when {
        ms < 1000 -> "${ms.roundToLong()} ms"
        seconds < 60 -> magpieFixed(seconds, if (seconds < 10) 1 else 0) + " s"
        seconds < 3600 -> "${(seconds / 60).toLong()} min ${(seconds % 60).toLong()} s"
        seconds < 86_400 -> "${(seconds / 3600).toLong()} h ${((seconds % 3600) / 60).toLong()} min"
        else -> "${(seconds / 86_400).toLong()} d ${((seconds % 86_400) / 3600).toLong()} h"
    }
}

/** Bytes: "512 B", "12.4 KB", "3.1 MB". */
internal fun magpieBytes(bytes: Long?): String = when {
    bytes == null || bytes < 0 -> "—"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> magpieFixed(bytes / 1024.0, 1) + " KB"
    bytes < 1024L * 1024 * 1024 -> magpieFixed(bytes / (1024.0 * 1024), 1) + " MB"
    else -> magpieFixed(bytes / (1024.0 * 1024 * 1024), 1) + " GB"
}

/**
 * A time the plugin wrote: ISO 8601 ("2026-12-17T02:14:31.38+00:00", a date alone counting as its midnight UTC), or
 * epoch seconds or milliseconds as a number. Null when it's none of those.
 */
@OptIn(ExperimentalTime::class)
internal fun magpieInstant(text: String?): Instant? {
    val value = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    value.toDoubleOrNull()?.let { number ->
        val millis = if (number > 100_000_000_000) number else number * 1000
        return Instant.fromEpochMilliseconds(millis.roundToLong())
    }
    val iso = if (value.length == 10 && value[4] == '-') value + "T00:00:00Z" else value
    return runCatching { Instant.parse(iso) }.getOrNull()
        // Without a zone, as UTC.
        ?: runCatching { Instant.parse(iso + "Z") }.getOrNull()
}

/** How long ago [text] (see [magpieInstant]) was, in words: "just now", "5 min ago", "3 h ago", "2 d ago". */
@OptIn(ExperimentalTime::class)
@Composable
internal fun magpieAgo(text: String?, now: Instant = Clock.System.now()): String {
    val at = magpieInstant(text) ?: return "—"
    val seconds = (now - at).inWholeSeconds
    return when {
        seconds < 45 -> stringResource(Res.string.magpie_just_now)
        seconds < 3600 -> stringResource(Res.string.magpie_minutes_ago, ((seconds + 30) / 60).toInt().coerceAtLeast(1))
        seconds < 86_400 -> stringResource(Res.string.magpie_hours_ago, (seconds / 3600).toInt())
        else -> stringResource(Res.string.magpie_days_ago, (seconds / 86_400).toInt())
    }
}

/**
 * How long until [text] (see [magpieInstant]), in words: "in 5 min", "in 3 h 10 min"; "now" once it's passed.
 * For quota resets.
 */
@OptIn(ExperimentalTime::class)
@Composable
internal fun magpieUntil(text: String?, now: Instant = Clock.System.now()): String {
    val at = magpieInstant(text) ?: return "—"
    val seconds = (at - now).inWholeSeconds
    return if (seconds <= 0) stringResource(Res.string.magpie_now) else stringResource(Res.string.magpie_in, magpieDuration(seconds * 1000.0))
}
