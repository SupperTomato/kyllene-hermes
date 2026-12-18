package dev.hermeskotlin.android.wear

import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.wear.WakeOneStart
import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.ui.voice.WakeListening3Phrases
import dev.hermeskotlin.ui.voice.isVoiceChatActiveOrStarting
import dev.hermeskotlin.ui.voice.LaterRepliesAloud
import dev.hermeskotlin.ui.voice.LaterRepliesInput
import dev.hermeskotlin.ui.voice.SpokenDevice
import dev.hermeskotlin.ui.voice.SpokenReplyDevices
import dev.hermeskotlin.ui.voice.VoiceController
import dev.hermeskotlin.wearlink.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.koin.core.Koin

/*
 * Talk on the watch, round 4 (talkwatch4), the phone's side: each reply read on one device (upstream PR #660). The watch
 * link becomes SpokenReplyDevices' watch reader, so a reply due on the watch is offered there first and read on the phone
 * only when the watch can't take it; a request spoken on the watch arms Read background results aloud (off by default)
 * for the watch's chat, read on the watch.
 */

/** Hooks the watch link into the app's spoken replies; [voice] and [laterOn] are Read background results aloud's. */
fun startTalkWatch4(koin: Koin, voice: VoiceController, laterOn: StateFlow<Boolean>, main: CoroutineScope) {
    val relay = koin.getOrNull<WatchRelay>() ?: return
    val settings = koin.get<SettingsStore>()
    SpokenReplyDevices.watchOutput = { relay.phoneReplies.watchOutput() }
    SpokenReplyDevices.watchReader = { chat, _, text -> relay.readOnWatch(chat.gateway, chat.profile, text) }
    SpokenReplyDevices.watchEarphonesReader = { chat, text -> relay.readOnWatch(chat.gateway, chat.profile, text, earphonesOnly = true) }
    main.launch { settings.settings.collect { SpokenReplyDevices.byEarphones = it?.readRepliesByEarphones == true } }
    relay.onSpokenAsk = { chat -> main.launch { LaterRepliesInput.spoken(chat, SpokenDevice.Watch) } }
    // The watch's wake phrase (upstream PR #661): the phone's switch and its phrases, sent with each status.
    relay.wakeSettings = {
        settings.settings.value?.let { WatchWakeSettings(on = it.watchWakePhrase, phrases = if (it.watchWakePhrase) WakeListening3Phrases.all(it) else emptyList()) }
    }
    // The watch's own chat, followed while a request spoken there armed it.
    LaterRepliesAloud(koin.get(), voice, laterOn, main, open = relay.session).start()
}

/** The watch's new messages ([TalkWatch4Paths]) for WearBridgeService; any other path is ignored. */
class TalkWatch4Bridge(private val relay: WatchRelay, private val outbox: WatchOutbox, private val scope: CoroutineScope) {
    fun onMessage(node: String, path: String, data: ByteArray) {
        when (path) {
            // The watch heard its wake phrase: one start per utterance across the two (WakeClaims), and none over a
            // voice chat on the phone.
            WatchWakePaths.CLAIM -> WearJson.decode<WakeClaim>(data)?.let { claim ->
                val granted = WakeOneStart.claims.watchClaims(phoneVoiceOn = isVoiceChatActiveOrStarting())
                scope.launch { runCatching { outbox.send(node, WatchWakePaths.GRANT, WearJson.encode(WakeGrant(claim.id, granted))) } }
            }
            TalkWatch4Paths.OUTPUT -> WearJson.decode<WatchOutput>(data)?.let { relay.phoneReplies.output(node, it) }
            TalkWatch4Paths.PHONE_REPLY_ACK -> WearJson.decode<PhoneReplyAck>(data)?.let { relay.phoneReplies.accepted(it.replyId) }
            TalkWatch4Paths.PHONE_REPLY_STOP -> WearJson.decode<PhoneReplyStop>(data)?.let { relay.phoneReplies.stopped(it.replyId, it.finished) }
        }
    }
}
