package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings

/**
 * Whether the voice keeps the screen from sleeping, beside Read aloud's own rule: always while dictation records (a
 * screen that went dark mid-sentence cut the recording off), and through a voice chat unless
 * [AppSettings.voiceKeepScreenOn] is off, so it can be followed with the phone in a car holder.
 */
internal fun voiceKeepsScreenOn(voiceChat: VoiceChatState, dictation: DictationState, settings: AppSettings): Boolean =
    dictation.recording || voiceChat.phase != VoicePhase.Off && settings.voiceKeepScreenOn
