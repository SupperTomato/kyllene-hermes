package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.DeviceSpeech
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.phoneVoiceTakesOver

/** How a voice chat's narration line is said (VoiceController.sayLine, voicefix4). */
internal sealed interface Voicefix4LineVoice {
    /** The picked voice made [audio]: it's played, and kept for the next time the line comes. */
    class Clip(val audio: SpokenAudio) : Voicefix4LineVoice

    /** This phone's Kokoro, or a speech server that's down, couldn't make it: the phone's own [device] says it. */
    class Device(val device: DeviceSpeech) : Voicefix4LineVoice

    /** Nothing says it: the gateway failed, or there's no phone voice to fall back on. A line isn't worth an error. */
    data object Silent : Voicefix4LineVoice
}

/**
 * How a narration line is said, from what the picked voice [made] of it: its clip; where This phone's Kokoro or a speech
 * server that's down couldn't make one ([phoneVoiceTakesOver]), the phone's own voice [device] (null when Settings'
 * phone voice is off or there's none); otherwise nothing, as before. Never the gateway's: AudioApi.speak doesn't ask it.
 */
internal fun voicefix4LineVoice(made: ApiResult<SpokenAudio>, device: DeviceSpeech?): Voicefix4LineVoice = when {
    made is ApiResult.Success -> Voicefix4LineVoice.Clip(made.value)
    device != null && phoneVoiceTakesOver(made) -> Voicefix4LineVoice.Device(device)
    else -> Voicefix4LineVoice.Silent
}
