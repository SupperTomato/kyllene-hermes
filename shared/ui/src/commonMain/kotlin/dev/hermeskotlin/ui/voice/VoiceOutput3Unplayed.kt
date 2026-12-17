package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.UnplayedReply
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/** One reading of reply [key]: [interrupted] when something else cut it off (another reading, a voice chat). */
internal class VoiceOutput3ReadingTicket(val key: String) {
    @Volatile var interrupted = false
}

/**
 * Keeps reply [key] ([reply], as the chat shows it) for a Replay as its reading starts (Settings › Voice › Keep replies
 * that didn't play), so a reading the app is closed in the middle of is still there next time.
 */
internal fun voiceOutput3KeepUnplayed(scope: CoroutineScope, prefs: AppSettings, key: String, reply: String, gateway: GatewayUrl, profile: String?, session: String?) {
    if (!prefs.voiceOutput3.keepUnplayed) return
    val store = VoiceOutput3Services.unplayed() ?: return
    scope.launch { store.keep(UnplayedReply(key, gateway.value, profile, session, reply, Clock.System.now().toEpochMilliseconds())) }
}

/**
 * A reading ended: heard to its end ([whole]) or stopped on purpose (cancelled, not [VoiceOutput3ReadingTicket.interrupted]),
 * it isn't offered again; broken off (an error, earphones gone and then stopped elsewhere, another reading), it stays.
 */
internal fun voiceOutput3ReadingEnded(scope: CoroutineScope, ticket: VoiceOutput3ReadingTicket, whole: Boolean, cancelled: Boolean) {
    if (!voiceOutput3Heard(whole, cancelled, ticket.interrupted)) return
    val store = VoiceOutput3Services.unplayed() ?: return
    scope.launch { store.heard(ticket.key) }
}

/** Whether a reading that ended so is done with: heard whole, or stopped by the person (not cut off by something else). */
internal fun voiceOutput3Heard(whole: Boolean, cancelled: Boolean, interrupted: Boolean): Boolean = whole || (cancelled && !interrupted)
