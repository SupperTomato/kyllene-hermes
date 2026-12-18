package dev.hermeskotlin.core.voice

import java.time.LocalTime

actual fun voice4MinuteOfDay(): Int = LocalTime.now().let { it.hour * 60 + it.minute }
