package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.media.AndroidAudioWaveDecoder
import dev.hermeskotlin.core.media.AudioWaveDecoder

private val decoder by lazy { AndroidAudioWaveDecoder() }

internal actual fun platformAudioWaveDecoder(): AudioWaveDecoder? = decoder
