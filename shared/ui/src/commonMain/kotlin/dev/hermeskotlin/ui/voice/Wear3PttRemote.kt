package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.wearlink.Wear3PttPhase

/** What one press or release of the watch's remote does to the phone's voice. */
internal enum class Wear3PttAction {
    /** Start the voice chat on screen (as its voice button does). */
    StartVoice,
    /** Open a voice chat: none is on screen, but Kyllene is in front, so one may start. */
    OpenVoiceChat,
    /** Talk's one button: record now, or send what was recorded. */
    Talk,
    /** Hands-free and it has heard you: send it now. */
    SendNow,
    /** Cut the reply being read: hands-free listens again after it. */
    SkipSpeech,
    /** Nothing to do. */
    Nothing,
}

/**
 * The watch's push-to-talk remote (R3-12-2, after TheSethRose/Hermes-Walkie-Talkie's wear PTT; reimplemented, it has
 * no licence): what a press ([down]) or a release does to [chat], the voice chat bound on the phone (null: none is), and
 * what the watch is told. [canStart]: Kyllene is in front, so the microphone may open for a voice chat started now;
 * from behind, Android refuses it, so the person is asked to open one on the phone first.
 */
internal fun wear3PttDecision(chat: VoiceChatState?, down: Boolean, canStart: Boolean): Pair<Wear3PttAction, Wear3PttPhase> {
    if (!down) {
        return when {
            chat == null || chat.phase == VoicePhase.Off -> Wear3PttAction.Nothing to Wear3PttPhase.Idle
            chat.live -> Wear3PttAction.Nothing to Wear3PttPhase.Busy
            chat.pressToTalk && chat.talking -> Wear3PttAction.Talk to Wear3PttPhase.Sending
            !chat.pressToTalk && canSendNow(chat) -> Wear3PttAction.SendNow to Wear3PttPhase.Sending
            else -> Wear3PttAction.Nothing to Wear3PttPhase.Idle
        }
    }
    return when {
        chat == null -> if (canStart) Wear3PttAction.OpenVoiceChat to Wear3PttPhase.Starting else Wear3PttAction.Nothing to Wear3PttPhase.NoVoiceChat
        chat.phase == VoicePhase.Off -> if (canStart) Wear3PttAction.StartVoice to Wear3PttPhase.Starting else Wear3PttAction.Nothing to Wear3PttPhase.NoVoiceChat
        chat.live -> Wear3PttAction.Nothing to Wear3PttPhase.Busy
        chat.phase == VoicePhase.Connecting -> Wear3PttAction.Nothing to Wear3PttPhase.Starting
        chat.pressToTalk && chat.talking -> Wear3PttAction.Nothing to Wear3PttPhase.Recording
        chat.pressToTalk && chat.waitingToTalk -> Wear3PttAction.Talk to Wear3PttPhase.Recording
        // Push to talk over Hermes or its voice: the button cuts in and records.
        chat.pressToTalk && chat.inputMode == dev.hermeskotlin.core.settings.VoiceInputMode.PushToTalk &&
            (chat.phase == VoicePhase.Speaking || chat.phase == VoicePhase.Thinking) -> Wear3PttAction.Talk to Wear3PttPhase.Recording
        chat.pressToTalk -> Wear3PttAction.Nothing to Wear3PttPhase.Busy
        chat.phase == VoicePhase.Listening -> Wear3PttAction.Nothing to Wear3PttPhase.Recording
        chat.phase == VoicePhase.Speaking -> Wear3PttAction.SkipSpeech to Wear3PttPhase.Recording
        else -> Wear3PttAction.Nothing to Wear3PttPhase.Busy
    }
}

/**
 * The phone's side of the watch's remote: each press or release works the voice chat bound to the earphones' buttons
 * ([VoiceButton]), out of sight too, and says what it did. Main thread only.
 */
object Wear3PttRemote {
    /**
     * A press ([down]) or a release from the watch. [canStart]: Kyllene is in front. [openVoiceChat] opens a voice chat
     * where none is on screen.
     */
    fun press(down: Boolean, canStart: Boolean, openVoiceChat: () -> Unit): Wear3PttPhase {
        val bound = VoiceButton.boundVoice()
        val (action, phase) = wear3PttDecision(bound?.first?.chat?.value, down, canStart)
        when (action) {
            Wear3PttAction.StartVoice -> bound?.second?.invoke()
            Wear3PttAction.OpenVoiceChat -> openVoiceChat()
            Wear3PttAction.Talk -> bound?.first?.talk()
            Wear3PttAction.SendNow -> bound?.first?.sendNow()
            Wear3PttAction.SkipSpeech -> bound?.first?.skipSpeech()
            Wear3PttAction.Nothing -> Unit
        }
        return phase
    }
}
