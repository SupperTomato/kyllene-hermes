package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.VoiceHeadsetAudio
import kotlinx.coroutines.Job

/**
 * Talk waiting at Ready stops when its earphones go (upstream PR #636, the part round 3 left out). The chained chat, Read
 * aloud, live calls and the watch already stop rather than move to the phone's speaker (VoiceHeadsetRouting). Talk at
 * Ready lets its audio route go between requests, so the chat's own route can't hear the earphones go: this watches
 * them meanwhile and ends [chat] ([onLost], which says why) if they do, so the next reply is never read out loud from a
 * phone in a pocket. The returned action stops watching; null where the player can't tell.
 */
internal fun talkEarphonesWatch(player: SpeechPlayer, chat: Job?, onLost: (Job?) -> Unit): (() -> Unit)? =
    (player as? VoiceHeadsetAudio)?.watchOutput { onLost(chat) }
