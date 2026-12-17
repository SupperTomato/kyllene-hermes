package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.media.AudioWaveDecoder

/** The desktop has no decoder for waveforms: its clips keep the plain seek bar. */
internal actual fun platformAudioWaveDecoder(): AudioWaveDecoder? = null
