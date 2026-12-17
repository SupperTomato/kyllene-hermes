package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.LIVE_SAMPLE_RATE
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceDraft
import dev.hermeskotlin.core.voice.VoiceDraftStore
import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.core.voice.wav
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.koin.mp.KoinPlatform

/** The voice message being put together, as its panel shows it. */
data class VoiceDraftState(
    /** The panel is up over the composer. */
    val open: Boolean = false,
    val recording: Boolean = false,
    val playing: Boolean = false,
    /** Parts recorded so far, and how long they play together. */
    val parts: Int = 0,
    val millis: Long = 0,
    /** The microphone's level while it records, 0..1. */
    val level: Float = 0f,
    /** The whole of it is on its way to be written down. */
    val writing: Boolean = false,
    val error: String? = null,
) {
    val hasAudio: Boolean get() = millis > 0
}

/**
 * A long spoken message recorded in parts: record, pause (to read a reply, say), play it back, record more, then have
 * the whole of it written down once (`/api/audio/transcribe`) and sent as one message. The draft is kept on the device
 * ([VoiceDraftStore]) until then, so leaving the chat or the app keeps it; the microphone never starts by itself.
 */
class VoiceDraftController(
    private val recorder: VoiceRecorder,
    private val player: SpeechPlayer,
    private val audio: AudioApi,
    private val store: VoiceDraftStore,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(VoiceDraftState())
    val state: StateFlow<VoiceDraftState> = _state.asStateFlow()

    /** The chat the panel is for, by [chatKey]. */
    private var chat: String? = null
    /** The audio so far, the parts one after another. */
    private var pcm = ByteArray(0)
    private var parts = 0
    private var recording: Job? = null
    private var playing: Job? = null

    /**
     * The panel for [chatKey]'s chat: its kept draft, if the one kept is this chat's. Another chat's draft stays kept
     * for that chat; starting a new one here replaces it.
     */
    fun open(chatKey: String) {
        stopAll()
        chat = chatKey
        pcm = ByteArray(0)
        parts = 0
        _state.value = VoiceDraftState(open = true)
        scope.launch {
            val kept = store.load()?.takeIf { it.chat == chatKey } ?: return@launch
            if (chat != chatKey || parts > 0) return@launch
            pcm = kept.pcm
            parts = kept.parts
            _state.update { it.copy(parts = parts, millis = kept.millis) }
        }
    }

    /** The chat on screen is now [chatKey]: the panel goes if it was another's, its draft kept. */
    fun follow(chatKey: String?) {
        if (chat != null && chatKey != chat) close()
    }

    /** Hides the panel; the microphone and the playback stop, the draft is kept. */
    fun close() {
        stopAll()
        chat = null
        _state.value = VoiceDraftState()
    }

    /** Records the next part, after what's there; [pause] ends it. */
    fun record() {
        val key = chat ?: return
        if (recording?.isActive == true || _state.value.writing) return
        stopPlaying()
        // A voice chat on any screen has the microphone.
        if (VoiceChats.on) {
            scope.launch { _state.update { it.copy(error = getString(Res.string.voice_error_call_on)) } }
            return
        }
        val left = VoiceDraftStore.MAX_MILLIS - millisOf(pcm.size)
        if (left <= 0) return
        val part = ArrayList<ByteArray>()
        // What it adds to: kept with the new part even when the panel goes meanwhile (another chat, the app away).
        val before = pcm
        val partsBefore = parts
        _state.update { it.copy(recording = true, error = null) }
        recording = scope.launch {
            try {
                recorder.recordLive(
                    // Pauses to think don't end a part, nor does quiet: only Pause, or the limit.
                    VoiceActivity(silenceMs = Long.MAX_VALUE / 4, idleMs = 0, maxMs = left),
                    onLevel = { level -> _state.update { it.copy(level = level) } },
                    onSpeech = {},
                    // On the recorder's thread; read back here once the recording has returned.
                    onAudio = { part += it },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: getString(Res.string.voice_error_microphone)) }
            } finally {
                val added = ByteArray(part.sumOf { it.size }).also { out ->
                    var at = 0
                    part.forEach { chunk -> chunk.copyInto(out, at); at += chunk.size }
                }
                if (added.isNotEmpty()) {
                    val draft = VoiceDraft(key, partsBefore + 1, before + added)
                    if (chat == key) {
                        pcm = draft.pcm
                        parts = draft.parts
                    }
                    // Saved even as the screen closes: the draft outlives it.
                    withContext(NonCancellable) { runCatching { store.save(draft) } }
                }
                if (chat == key) _state.update { it.copy(recording = false, level = 0f, parts = parts, millis = millisOf(pcm.size)) }
            }
        }
    }

    /** Ends the part being recorded, and keeps it. */
    fun pause() {
        if (recording?.isActive == true) recorder.finish()
    }

    /** Plays the whole draft back; again stops it. */
    fun play() {
        if (playing?.isActive == true) return stopPlaying()
        if (pcm.isEmpty() || recording?.isActive == true) return
        val clip = SpokenAudio(wav(pcm, LIVE_SAMPLE_RATE), "audio/wav")
        _state.update { it.copy(playing = true) }
        playing = scope.launch {
            try {
                player.play(clip)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: getString(Res.string.voice_error_play_reply)) }
            } finally {
                _state.update { it.copy(playing = false) }
            }
        }
    }

    fun stopPlaying() {
        playing?.cancel()
        playing = null
    }

    /** Throws the draft away, kept copy and all. */
    fun discard() {
        stopAll()
        pcm = ByteArray(0)
        parts = 0
        _state.update { VoiceDraftState(open = it.open) }
        scope.launch { runCatching { store.discard() } }
    }

    /**
     * Has the whole draft written down by [gateway]'s speech-to-text (with [profile]'s) and hands the words to [send];
     * the draft goes once they're sent. When it can't be written down, it's kept, and the panel says so.
     */
    fun writeDown(gateway: GatewayUrl, profile: String?, send: (String) -> Unit) {
        if (pcm.isEmpty() || _state.value.writing) return
        pause()
        stopPlaying()
        val key = chat ?: return
        _state.update { it.copy(writing = true, error = null) }
        scope.launch {
            // A part still being closed off goes with it.
            recording?.join()
            val words = when (val result = audio.transcribe(gateway, wav(pcm, LIVE_SAMPLE_RATE), "audio/wav", profile)) {
                is ApiResult.Success -> result.value.trim()
                else -> null
            }
            if (words.isNullOrEmpty()) {
                _state.update { it.copy(writing = false, error = getString(Res.string.listen_draft_failed)) }
                return@launch
            }
            if (chat == key) {
                send(words)
                pcm = ByteArray(0)
                parts = 0
                runCatching { store.discard() }
                _state.value = VoiceDraftState()
                chat = null
            } else {
                _state.update { it.copy(writing = false) }
            }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private fun stopAll() {
        pause()
        recording?.cancel()
        stopPlaying()
    }

    private fun millisOf(bytes: Int): Long = bytes / 2 * 1_000L / LIVE_SAMPLE_RATE

    companion object {
        /** The app's, with its microphone, voice and speech-to-text; none where the app has no Koin (previews). */
        fun fromApp(scope: CoroutineScope): VoiceDraftController? = runCatching {
            KoinPlatform.getKoinOrNull()?.let { koin ->
                VoiceDraftController(koin.get(), koin.get(), koin.get(), koin.get(), scope)
            }
        }.getOrNull()
    }
}
