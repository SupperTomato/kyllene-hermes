package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.voice.LiveAudioOutput
import dev.hermeskotlin.core.voice.LiveCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One Qwen-Audio live call as a [LiveCall]: a WebSocket to [url] (the user's Qwen server or Luna's proxy in front of
 * DashScope), the microphone streamed up once the session is set up, the voice played as it comes, and its events
 * translated for LiveConversation by [QwenLiveBridge]. One call per instance.
 */
class QwenLiveCall(
    private val url: String,
    private val key: String?,
    private val voice: String?,
    private val sockets: QwenSockets,
    private val audio: QwenAudio,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val startTimeoutMs: Long = START_TIMEOUT_MS,
    private val holdMs: Long = QwenLiveBridge.HOLD_MS,
) : LiveCall {
    private val incoming = Channel<String>(Channel.UNLIMITED)
    override val events: ReceiveChannel<String> = incoming

    private val lock = Any()
    private var bridge = QwenLiveBridge(voice)
    @Volatile private var socket: QwenSocket? = null
    @Volatile private var closedHere = false
    @Volatile private var muted = false
    @Volatile private var live = false
    private val up = CompletableDeferred<String?>()

    override val audioOutput: LiveAudioOutput? get() = audio.audioOutput

    override fun useSystemAudioRouting() = audio.useSystemAudioRouting()

    override suspend fun connect(answer: suspend (offerSdp: String) -> String) {
        val history = decodeQwenHistory(answer(QWEN_LIVE_OFFER))
        synchronized(lock) { bridge = QwenLiveBridge(voice, history) }
        val opened = try {
            sockets.open(url, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            close()
            throw IllegalStateException(friendlyQwenError(e.message), e)
        }
        if (closedHere) {
            opened.close()
            throw IllegalStateException(friendlyQwenError(null))
        }
        socket = opened
        scope.launch { read(opened) }
        // Up once the session is set up; a server that refuses it says why.
        val failure = withTimeoutOrNull(startTimeoutMs) { up.await() }
        if (!live) {
            val why = failure ?: if (up.isCompleted) friendlyQwenError(null) else SETUP_TIMEOUT
            close()
            throw IllegalStateException(why)
        }
        try {
            audio.onOutputLost {
                // Earphones taken out: hung up here, as GPT-Live's call does, not a drop to dial again.
                closedHere = true
                close()
            }
            audio.start { pcm -> if (!muted && live) socket?.send(QwenClientEvents.appendAudio(pcm)) }
        } catch (e: CancellationException) {
            close()
            throw e
        } catch (e: Exception) {
            close()
            throw IllegalStateException(e.message ?: "The microphone isn't available.", e)
        }
    }

    private suspend fun read(opened: QwenSocket) {
        try {
            for (raw in opened.incoming) handle(opened, parseQwenServerEvent(raw))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The socket failed: the call dropped.
        } finally {
            up.complete(synchronized(lock) { bridge.setupFailure })
            incoming.close()
        }
    }

    private fun handle(opened: QwenSocket, event: QwenServerEvent) {
        val out = synchronized(lock) { bridge.fromServer(event) }
        out.toServer.forEach(opened::send)
        if (out.flushPlayback) audio.flush()
        out.audio?.let(audio::play)
        out.toConversation.forEach { incoming.trySend(it) }
        if (event == QwenServerEvent.SessionUpdated && !live && synchronized(lock) { bridge.started }) {
            live = true
            up.complete(null)
        }
        if (out.holding) {
            scope.launch {
                delay(holdMs)
                synchronized(lock) { bridge.releaseHeld() }.forEach { incoming.trySend(it) }
            }
        }
        out.fatal?.let { why ->
            up.complete(why)
            opened.close()
        }
    }

    override fun send(event: String): Boolean {
        val open = socket ?: return false
        if (closedHere) return false
        val out = synchronized(lock) { bridge.fromConversation(event) }
        var sent = true
        for (text in out) sent = open.send(text) && sent
        return sent
    }

    override fun speaking(): Boolean = !closedHere && audio.speaking()

    override fun micLevel(): Float = if (muted || closedHere) 0f else audio.micLevel()

    /** Open while its socket is: a Qwen call has no stall to wait out. */
    override fun linked(): Boolean = true

    /** Hung up here (or its earphones taken out) isn't lost; the socket closing or failing is. */
    override fun dropped(): Boolean = !closedHere

    override fun setMuted(muted: Boolean) {
        this.muted = muted
    }

    override fun close() {
        closedHere = true
        live = false
        socket?.close()
        socket = null
        runCatching { audio.close() }
        incoming.close()
        up.complete(null)
        scope.cancel()
    }

    companion object {
        const val START_TIMEOUT_MS = 10_000L
        const val SETUP_TIMEOUT = "The Qwen server didn’t set the call up in time. Check its address and model."
    }
}
