package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.LiveCallEngine
import dev.hermeskotlin.core.storage.KeyValueStore
import dev.hermeskotlin.core.voice.LiveAnswer
import dev.hermeskotlin.core.voice.LiveCalls
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.VoiceLiveStatus
import dev.hermeskotlin.core.voice.qwen.QWEN_LIVE_ENGINE
import dev.hermeskotlin.core.voice.qwen.QwenLivePlatform
import dev.hermeskotlin.core.voice.qwen.QwenLiveServer
import dev.hermeskotlin.core.voice.qwen.QwenLiveServers
import dev.hermeskotlin.core.voice.qwen.encodeQwenHistory
import dev.hermeskotlin.core.voice.qwen.qwenLivePlatform
import org.koin.mp.KoinPlatform

/**
 * A live call through Qwen-Audio (Settings › Voice › Live call engine), in place of GPT-Live: the same
 * [LiveConversation], call screen, transcript, mute, tasks, redial and standby, with Qwen's calls ([calls]) and an
 * "answer" that only carries the call's opening history ([answer]); the gateway isn't asked for a GPT-Live session.
 */
internal class Engines4QwenLive(private val server: QwenLiveServer, private val url: String, private val platform: QwenLivePlatform) {
    val calls = LiveCalls { platform.newCall(url, server.key.ifBlank { null }, server.voice.ifBlank { null }) }

    /** What the gateway's GPT-Live check would say when the call can start: Qwen doesn't need the gateway's voice. */
    val status: ApiResult<VoiceLiveStatus> = ApiResult.Success(VoiceLiveStatus(mode = "gpt-live", available = true, model = QWEN_LIVE_ENGINE))

    /** The "answer" to the call's offer: the history it opens with (QwenLiveCall reads it back). */
    fun answer(history: List<LiveHistoryMessage>): LiveAnswer = LiveAnswer(sdp = encodeQwenHistory(history), engine = QWEN_LIVE_ENGINE)

    /** [gateway]'s redial with Qwen's calls and answers: what's said while it's down is still kept and written down. */
    fun redial(gateway: LiveRedial): LiveRedial = LiveRedial(
        newCall = calls::create,
        answer = { _, history -> answer(history) },
        onNewCall = gateway.onNewCall,
        onReplaced = {},
        gap = gateway.gap,
        retries = gateway.retries,
        graceMs = gateway.graceMs,
        delayMs = gateway.delayMs,
    )
}

/**
 * The Qwen engine when [options] picked it and its server is set up on a device that can make the call; null keeps
 * GPT-Live, as before. A server not set up (or an address that isn't one) leaves GPT-Live in place.
 */
internal suspend fun engines4QwenLiveFor(options: VoiceOptions): Engines4QwenLive? {
    if (options.liveEngine != LiveCallEngine.Qwen) return null
    val store = runCatching { Engines4QwenLiveSource.store() }.getOrNull() ?: return null
    val server = runCatching { QwenLiveServers(store).load() }.getOrNull() ?: return null
    val url = server.url ?: return null
    val platform = runCatching { Engines4QwenLiveSource.platform() }.getOrNull() ?: return null
    return Engines4QwenLive(server, url, platform)
}

/** Where the Qwen engine's store and calls come from: the app's, unless a test gives its own. */
internal object Engines4QwenLiveSource {
    var store: () -> KeyValueStore? = { KoinPlatform.getKoinOrNull()?.getOrNull<KeyValueStore>() }
    var platform: () -> QwenLivePlatform? = { qwenLivePlatform() }

    fun reset() {
        store = { KoinPlatform.getKoinOrNull()?.getOrNull<KeyValueStore>() }
        platform = { qwenLivePlatform() }
    }
}
