package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.settings.VoiceInputMode
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceHeadsetAudio
import dev.hermeskotlin.core.wear.PhoneReplyOutput
import dev.hermeskotlin.core.wear.ReplyOutput
import dev.hermeskotlin.core.wear.VoiceDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * Each reply read on one device, the phone or the paired watch (upstream PR #660, talkwatch4). Where replies are read
 * stays as today unless Settings › Voice › Read replies where your earphones are is on (off by default until it has run
 * on the watch): then a watch request's reply is read on the phone when only the phone has earphones ([PhoneReplyVoice],
 * through WatchRelay), and a phone Talk request's on the watch when only the watch has them ([TalkWatchReply]).
 */

/** Earphones (or a headset) are connected to the phone now; false where the player can't tell. */
internal fun SpeechPlayer.earphonesNow(): Boolean = (this as? VoiceHeadsetAudio)?.earphonesConnected() == true

/**
 * The phone reading aloud a reply the watch asked for, through the chained chat's route: earphones that go stop it,
 * and it never moves on to the phone's speaker; picked for its earphones, it plays only if they're still there once the
 * route is open. A voice chat starting on the phone stops it ([VoiceChats.quietWith]); none is on when it starts.
 */
class PhoneReplyVoice(private val player: SpeechPlayer) : PhoneReplyOutput {
    override fun earphones(): Boolean = player.earphonesNow()

    override fun free(): Boolean = !VoiceChats.on

    override suspend fun play(earphonesOnly: Boolean, next: suspend (index: Int) -> SpokenAudio?): Boolean {
        if (!free()) return false
        var started = true
        coroutineScope {
            var reading: Job? = null
            var lost = false
            val unquiet = VoiceChats.quietWith(this@PhoneReplyVoice) {
                lost = true
                reading?.cancel()
            }
            // The route first, so the first clip already plays through it. Earphones gone: nothing more plays.
            val close = (player as? VoiceHeadsetAudio)?.chainedChatAudio(talkOver = false, callAudio = false) {
                lost = true
                reading?.cancel()
            } ?: player.chainedChatAudio()
            try {
                if (earphonesOnly && !player.earphonesNow()) {
                    started = false
                    return@coroutineScope
                }
                if (lost) return@coroutineScope
                val job = launch {
                    var index = 0
                    while (true) player.play(next(index++) ?: break)
                }
                reading = job
                if (lost) job.cancel()
                job.join()
            } finally {
                close()
                unquiet()
            }
        }
        return started
    }
}

/** A phone Talk request's reply read on the watch, with Read replies where your earphones are on. */
internal object TalkWatchReply {
    /**
     * Whether this Talk request's reply goes to the watch: the switch on, Talk (not a live call), earphones on the watch
     * and none on the phone, and the watch said it can play.
     */
    fun picked(chat: VoiceChatState, player: SpeechPlayer): Boolean {
        if (!SpokenReplyDevices.byEarphones || chat.inputMode != VoiceInputMode.Talk || chat.live) return false
        val watch = SpokenReplyDevices.watchOutput?.invoke() ?: return false
        if (!watch.canPlay || SpokenReplyDevices.watchEarphonesReader == null) return false
        return ReplyOutput.choose(VoiceDevice.Phone, player.earphonesNow(), watch.earphones) == VoiceDevice.Watch
    }

    /**
     * Reads [text]: on the watch when [picked] at the start and still so now, else through [onPhone]. Picked for the
     * watch's earphones but not taken there (gone, refused): read on the phone only through its own earphones, never
     * its speaker. Skip and End cancel it there too.
     */
    suspend fun read(picked: Boolean, chat: VoiceChatState, player: SpeechPlayer, session: ChatSession, text: String, onPhone: suspend () -> Unit) {
        if (!picked) return onPhone()
        val took = picked(chat, player) && try {
            SpokenReplyDevices.watchEarphonesReader?.invoke(session, text) == true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!took && player.earphonesNow()) onPhone()
    }
}
