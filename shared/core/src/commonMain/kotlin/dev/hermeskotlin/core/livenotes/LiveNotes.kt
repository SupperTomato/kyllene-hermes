package dev.hermeskotlin.core.livenotes

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/*
 * Live notes: listens to a lecture or a meeting for as long as it goes, writes down what's said, and every few seconds
 * turns what's new into insight cards while keeping a running outline. After Hermes Companion's LiveNotesActivity,
 * LectureStt, InsightEngine and LectureLlm (MIT). Nothing goes to the gateway until Start: the words are written down
 * by the gateway's speech-to-text (`/api/audio/transcribe`) a stretch at a time, and the cards and outline come from its
 * one-shot model call (`llm.oneshot`), which opens no session, so no chat is touched.
 */

/** Where Live notes' words are written down and its cards made, for one gateway and profile. */
interface LiveNotesBackend {
    /** What was said in [recording]; blank for no words. Throws when it couldn't be written down. */
    suspend fun transcribe(recording: Recording): String

    /** The model's reply to [ask], null for none. Throws when the model couldn't be asked. */
    suspend fun ask(ask: LiveNotesAsk, maxTokens: Int): String?
}

/** [LiveNotesBackend] on [gateway]'s speech-to-text and one-shot model, under [profile]. */
class GatewayLiveNotesBackend(
    private val audio: AudioApi,
    private val connection: GatewayConnection,
    private val gateway: GatewayUrl,
    private val profile: String?,
) : LiveNotesBackend {
    override suspend fun transcribe(recording: Recording): String =
        when (val result = audio.transcribe(gateway, recording.bytes, recording.mimeType, profile)) {
            is ApiResult.Success -> result.value
            else -> throw IllegalStateException("Speech-to-text failed: $result")
        }

    override suspend fun ask(ask: LiveNotesAsk, maxTokens: Int): String? {
        val client = (connection.state.value as? ConnectionState.Connected)?.takeIf { it.gateway == gateway }?.client
            ?: throw IllegalStateException("Not connected to the gateway.")
        val reply = client.request(
            "llm.oneshot",
            buildJsonObject {
                put("instructions", ask.instructions)
                put("input", ask.input)
                put("temperature", 0.2)
                put("max_tokens", maxTokens)
                profile?.let { put("profile", it) }
            },
            timeoutMs = MODEL_TIMEOUT_MS,
        ) as? JsonObject
        return reply?.get("text")?.jsonPrimitive?.contentOrNull
    }

    private companion object {
        const val MODEL_TIMEOUT_MS = 60_000L
    }
}

/**
 * Keeps Live notes listening while Kyllene is out of sight or the screen is off: on Android a microphone foreground
 * service, whose notification says it's listening and has Stop.
 */
interface LiveNotesKeepAlive {
    /** Holds the listening up until [release]; [onStop] is the notification's Stop. False when the platform refused. */
    fun hold(onStop: () -> Unit): Boolean

    fun release()
}

/** What went wrong last, for the page to say; the listening goes on where it can. */
enum class LiveNotesProblem {
    /** The microphone couldn't record: the listening stopped. */
    Microphone,
    /** A stretch of speech couldn't be written down: its words are missing. */
    Transcription,
    /** The model couldn't be asked for cards or the outline: they wait for the next try. */
    Model,
}

data class LiveNotesState(
    /** The microphone is listening. */
    val listening: Boolean = false,
    /** Stop was pressed: the last words are being written down and the last cards made. */
    val finishing: Boolean = false,
    val doc: LiveNotesDoc = LiveNotesDoc(),
    /** The microphone's level, 0..1, while listening. */
    val level: Float = 0f,
    /** Stretches of speech heard and not yet written down. */
    val pending: Int = 0,
    /** Since when this listening has gone on (epoch milliseconds); null when it isn't. */
    val since: Long? = null,
    /** How long earlier listening in these notes went on. */
    val listenedMs: Long = 0,
    /** When these notes began (epoch milliseconds), for the export; null before the first Start. */
    val begunAt: Long? = null,
    val problem: LiveNotesProblem? = null,
    /** Seconds between cards, as the listening started with. */
    val cardSeconds: Int = LIVE_NOTES_CARD_SECONDS,
    /** Bumped when the page is asked to show (the notification was tapped). */
    val showRequests: Int = 0,
    /** A voice chat or live call has the microphone: listening is paused until it ends ([LiveNotesMic]). */
    val pausedForCall: Boolean = false,
) {
    val busy: Boolean get() = listening || finishing

    /** How long these notes have listened, at [now]. */
    fun listened(now: Long): Long = listenedMs + (since?.let { (now - it).coerceAtLeast(0) } ?: 0)
}

/** How Live notes paces itself. */
data class LiveNotesTiming(
    /** One stretch of speech ends at a pause this long, or after [maxStretchMs] with no pause. */
    val pauseMs: Long = 900,
    val maxStretchMs: Long = 25_000,
    /** The first outline after this long, then every [outlineMs]. */
    val firstOutlineMs: Long = 90_000,
    val outlineMs: Long = 150_000,
    /** How long Stop waits for the microphone to let go before it's taken from it. */
    val stopWaitMs: Long = 2_000,
)

const val LIVE_NOTES_CARD_SECONDS = 15

/** The app's Live notes: [scope] is the app's, [recorder] a microphone of its own, [keepAlive] the platform's. */
fun liveNotes(scope: CoroutineScope, recorder: VoiceRecorder, store: LiveNotesStore? = null, keepAlive: () -> LiveNotesKeepAlive?): LiveNotes =
    LiveNotes(scope, recorder, keepAlive, clock = { Clock.System.now().toEpochMilliseconds() }, store = store)
val LIVE_NOTES_CARD_CHOICES = listOf(10, 15, 30, 60)

/**
 * Live notes, app-wide: one listening at a time, kept while the page is closed (the notification and the page show it
 * goes on). [recorder] is its own microphone; [keepAlive] holds the app up while it listens (null where none is needed).
 */
class LiveNotes(
    private val scope: CoroutineScope,
    private val recorder: VoiceRecorder,
    private val keepAlive: () -> LiveNotesKeepAlive? = { null },
    private val clock: () -> Long,
    private val timing: LiveNotesTiming = LiveNotesTiming(),
    /** Where the notes are kept on the device until cleared (LiveNotesKeep.kt); null keeps them in memory only. */
    private val store: LiveNotesStore? = null,
) {
    private val _state = MutableStateFlow(LiveNotesState())
    val state: StateFlow<LiveNotesState> = _state.asStateFlow()

    private var session: Job? = null
    @Volatile private var stopRequested: CompletableDeferred<Unit>? = null

    init {
        // Notes kept from before a restart come back, then each change is written a moment after it settles.
        if (store != null) scope.launch {
            store.load()?.let { kept ->
                _state.update { if (it.doc.empty && !it.busy) it.copy(doc = kept.doc(), listenedMs = kept.listenedMs, begunAt = kept.begunAt) else it }
            }
            _state.map { LiveNotesKept.of(it) }.distinctUntilChanged().collectLatest { kept ->
                delay(SAVE_AFTER_MS)
                if (kept.sentences.isEmpty() && kept.cards.isEmpty() && kept.outline.isBlank()) store.delete() else store.save(kept)
            }
        }
    }

    /**
     * Starts listening, with the cards made every [cardSeconds] by [backend]; the notes so far go on. False when it's
     * already listening (or still finishing).
     */
    fun start(backend: LiveNotesBackend, cardSeconds: Int = LIVE_NOTES_CARD_SECONDS): Boolean {
        if (session?.isActive == true) return false
        val now = clock()
        val stop = CompletableDeferred<Unit>()
        stopRequested = stop
        _state.update {
            it.copy(
                listening = true, finishing = false, since = now, begunAt = it.begunAt ?: now, problem = null, level = 0f,
                cardSeconds = cardSeconds.coerceAtLeast(5),
            )
        }
        val held = keepAlive()
        held?.hold(onStop = ::stop)
        session = scope.launch {
            try {
                run(backend, cardSeconds.coerceAtLeast(5) * 1_000L, stop)
            } finally {
                held?.release()
                val end = clock()
                _state.update { it.copy(listening = false, finishing = false, level = 0f, since = null, listenedMs = it.listened(end)) }
            }
        }
        return true
    }

    /** Stops listening: what's been heard is still written down, and the last cards and outline made. */
    fun stop() {
        val stop = stopRequested ?: return
        stopRequested = null
        if (!stop.complete(Unit)) return
        recorder.finish()
        val end = clock()
        _state.update { it.copy(listening = false, finishing = true, level = 0f, since = null, listenedMs = it.listened(end)) }
    }

    /** Forgets the notes (keeping the context); not while listening. */
    fun clear() {
        if (_state.value.busy) return
        _state.update { LiveNotesState(doc = LiveNotesDoc(context = it.doc.context), cardSeconds = it.cardSeconds, showRequests = it.showRequests) }
        // Cleared means gone from the device too, at once.
        store?.let { kept -> scope.launch { kept.delete() } }
    }

    /** What the session is (course, topic, level, language), for the cards and the outline from now on. */
    fun setContext(context: String) = _state.update { it.copy(doc = it.doc.copy(context = context.trim())) }

    /** The notification was tapped: the page shows. */
    fun requestShow() = _state.update { it.copy(showRequests = it.showRequests + 1) }

    private suspend fun run(backend: LiveNotesBackend, cardMs: Long, stop: CompletableDeferred<Unit>) = coroutineScope {
        val heard = Channel<Recording>(Channel.UNLIMITED)
        // One stretch written down at a time, in the order they were said.
        val writer = launch { for (stretch in heard) write(backend, stretch) }
        val cards = launch {
            while (true) {
                delay(cardMs)
                makeCards(backend)
            }
        }
        val outline = launch {
            delay(timing.firstOutlineMs)
            while (true) {
                makeOutline(backend)
                delay(timing.outlineMs)
            }
        }
        // Music and the like stay paused for the whole listening, not taken and given back at every pause.
        val focus = recorder.holdAudioFocus()
        val listener = launch { listen(heard, stop) }
        // Stop: the stretch being recorded ends and is kept; a microphone that won't let go is taken from it.
        val stopper = launch {
            stop.await()
            recorder.finish()
            delay(timing.stopWaitMs)
            listener.cancel()
        }
        try {
            listener.join()
        } finally {
            focus()
            stopper.cancel()
            heard.close()
        }
        withContext(NonCancellable) {
            // Ended by the microphone failing rather than Stop: finishing still.
            if (stop.complete(Unit)) {
                stopRequested = null
                val end = clock()
                _state.update { it.copy(listening = false, finishing = true, since = null, listenedMs = it.listened(end)) }
            }
        }
        cards.cancel()
        outline.cancel()
        writer.join()
        // The last words get their cards, and the outline takes them in.
        makeCards(backend)
        makeOutline(backend)
    }

    private suspend fun listen(heard: Channel<Recording>, stop: CompletableDeferred<Unit>) = coroutineScope {
        val stretch = VoiceActivity(silenceMs = timing.pauseMs, idleMs = 0, maxMs = timing.maxStretchMs)
        // A voice chat taking the microphone ends the stretch being recorded: what was heard so far is kept (FU-1).
        val handOver = launch { LiveNotesMic.taken.collect { if (it) recorder.finish() } }
        try {
            while (!stop.isCompleted) {
                if (LiveNotesMic.taken.value) {
                    pauseForChat(stop)
                    continue
                }
                LiveNotesMic.recording(true)
                val recording = try {
                    recorder.record(stretch, onLevel = { level -> _state.update { if (it.listening) it.copy(level = level) else it } })
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(problem = LiveNotesProblem.Microphone) }
                    return@coroutineScope
                } finally {
                    LiveNotesMic.recording(false)
                }
                if (recording.heardSpeech && recording.bytes.size > MIN_STRETCH_BYTES) {
                    _state.update { it.copy(pending = it.pending + 1) }
                    heard.send(recording)
                }
            }
        } finally {
            handOver.cancel()
            LiveNotesMic.recording(false)
            _state.update { it.copy(pausedForCall = false) }
        }
    }

    /** Waits, paused, while a voice chat has the microphone; the transcript then marks the gap with its length. */
    private suspend fun pauseForChat(stop: CompletableDeferred<Unit>) {
        val from = clock()
        _state.update { it.copy(pausedForCall = true, level = 0f) }
        while (LiveNotesMic.taken.value && !stop.isCompleted) delay(MIC_CHECK_MS)
        val gap = clock() - from
        _state.update {
            val doc = if (it.doc.sentences.isEmpty()) it.doc else it.doc.copy(sentences = it.doc.sentences + liveNotesGapMarker(gap))
            it.copy(pausedForCall = false, doc = doc)
        }
    }

    private suspend fun write(backend: LiveNotesBackend, stretch: Recording) {
        val words = try {
            backend.transcribe(stretch)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        _state.update {
            when (words) {
                null -> it.copy(pending = it.pending - 1, problem = LiveNotesProblem.Transcription)
                else -> it.copy(
                    pending = it.pending - 1,
                    doc = it.doc.withSentence(words),
                    problem = it.problem.takeUnless { p -> p == LiveNotesProblem.Transcription },
                )
            }
        }
    }

    private suspend fun makeCards(backend: LiveNotesBackend) {
        val ask = LiveNotesPrompts.cards(_state.value.doc) ?: return
        val reply = askModel(backend, ask, CARD_TOKENS) ?: return
        val made = parseLiveNotesCards(reply, clock())
        _state.update { it.copy(doc = it.doc.withCards(made, ask.upTo).first) }
    }

    private suspend fun makeOutline(backend: LiveNotesBackend) {
        val ask = LiveNotesPrompts.outline(_state.value.doc) ?: return
        val reply = askModel(backend, ask, OUTLINE_TOKENS) ?: return
        val outline = liveNotesOutline(reply)
        _state.update { it.copy(doc = it.doc.withOutline(outline, ask.upTo)) }
    }

    /** The model's reply, "" for none; null when it couldn't be asked, which the page says until the next one goes. */
    private suspend fun askModel(backend: LiveNotesBackend, ask: LiveNotesAsk, tokens: Int): String? {
        val reply = try {
            withTimeoutOrNull(MODEL_WAIT_MS) { backend.ask(ask, tokens).orEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        _state.update {
            if (reply == null) it.copy(problem = LiveNotesProblem.Model)
            else it.copy(problem = it.problem.takeUnless { p -> p == LiveNotesProblem.Model })
        }
        return reply
    }

    private companion object {
        /** Under half a second of 16 kHz audio holds no words worth writing down. */
        const val MIN_STRETCH_BYTES = 16_000
        /** How often a pause for a voice chat looks whether the microphone is free again. */
        const val MIC_CHECK_MS = 250L
        /** How long the notes settle before they're written to the device. */
        const val SAVE_AFTER_MS = 1_000L
        const val CARD_TOKENS = 600
        const val OUTLINE_TOKENS = 900
        const val MODEL_WAIT_MS = 90_000L
    }
}
