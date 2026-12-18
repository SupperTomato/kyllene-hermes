package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechInputSource
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.settings.WYOMING_STT_PORT
import dev.hermeskotlin.core.settings.WYOMING_TTS_PORT
import dev.hermeskotlin.core.voice.LiveTranscription
import dev.hermeskotlin.core.voice.LiveTranscriptPurpose
import dev.hermeskotlin.core.voice.LiveTranscriptions
import dev.hermeskotlin.core.voice.SpeechStream
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import dev.hermeskotlin.core.voice.SpeechStreams
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.speakableText
import dev.hermeskotlin.core.voice.speechChunks
import dev.hermeskotlin.core.voice.wav
import dev.hermeskotlin.core.voice.PhantomFilteredTranscription
import dev.hermeskotlin.core.voice.withoutWhisperPhantom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Which engine wrote the last recording down or voiced the last words. */
enum class SpeechEngineUsed { Hermes, Wyoming, OnDevice, SpeechServer }

/**
 * Speech engines other than the gateway's, picked in Settings › Voice: a self-hosted Wyoming Whisper server or a model on
 * this phone for speech-to-text, a Wyoming Piper server for read-aloud. Each call answers null where the gateway should
 * do it instead: its source is Hermes, its engine can't take this audio, or it failed. A Wyoming server that failed
 * isn't tried again for a minute ([RETRY_AFTER]), so the gateway answers straight away meanwhile, as it does off the
 * home network.
 */
class SpeechEngines(
    private val prefs: () -> AppSettings,
    private val wyoming: WyomingSpeech = WyomingSpeech(systemWyomingConnector()),
    /** This phone's models; null where there are none (the desktop, the F-Droid build). */
    private val onDevice: () -> OnDeviceSpeech? = { null },
    private val clock: TimeSource = TimeSource.Monotonic,
    /** An OpenAI-compatible speech server (SpeechServer.kt) and where it is; null where the app has none. */
    private val server: SpeechServerSpeech? = null,
    private val serverCredentials: SpeechServerCredentials? = null,
    /** Kokoro on this phone (Engines4PhoneVoice.kt, Kokoro4PhoneVoice.kt); null where the app has none. */
    private val phoneKokoro: () -> KokoroVoice? = { dev.hermeskotlin.core.voice.VoiceOutput3Services.kokoro() },
    /** The phone's guess at each text's language, for what Kokoro reads. */
    private val phoneLanguages: suspend (List<String>) -> List<String?> = ::kokoro4DeviceLanguages,
) {
    @Volatile private var sttDown: TimeMark? = null

    @Volatile private var serverDown: TimeMark? = null

    /** How many transcripts were dropped as Whisper's phantoms (WhisperPhantoms.kt): a voice chat's "heard only noise". */
    @Volatile var droppedNoise: Int = 0
        private set

    private fun noteDropped() {
        droppedNoise++
    }

    @Volatile private var ttsDown: TimeMark? = null

    /** Which engine wrote the last recording down: what Settings' test shows. */
    @Volatile var lastInput: SpeechEngineUsed = SpeechEngineUsed.Hermes
        private set

    /** Which engine voiced the last words. */
    @Volatile var lastOutput: SpeechEngineUsed = SpeechEngineUsed.Hermes
        private set

    /** The phone's models, where there are any. */
    fun onDeviceSpeech(): OnDeviceSpeech? = onDevice()

    /**
     * What [audio] (a recording of type [mimeType]) says, or null for the gateway to write it down. A recording that
     * isn't 16-bit WAV goes to the gateway, which can read any.
     */
    suspend fun transcribe(gateway: GatewayUrl?, audio: ByteArray, mimeType: String): String? {
        val prefs = prefs()
        val text = when (prefs.speechInputSource) {
            SpeechInputSource.Hermes -> null
            SpeechInputSource.Wyoming -> {
                val address = wyomingStt(prefs, gateway)
                val pcm = if (address != null && "wav" in mimeType.lowercase()) SpeechPcm.fromWav(audio) else null
                if (address == null || pcm == null) null else attempt(::markSttDown) { wyoming.transcribe(address, pcm, whisperLanguage(prefs)) }
            }
            SpeechInputSource.OnDevice -> {
                val models = onDevice()?.takeIf { it.unsupported() == null && it.installed(prefs.onDeviceSpeechModel) }
                val pcm = if (models != null && "wav" in mimeType.lowercase()) SpeechPcm.fromWav(audio) else null
                if (models == null || pcm == null) {
                    null
                } else {
                    attempt({}) { models.transcribe(prefs.onDeviceSpeechModel, pcm.monoAt(ON_DEVICE_RATE), whisperLanguage(prefs)) }
                }
            }
        }
        lastInput = when {
            text == null -> SpeechEngineUsed.Hermes
            prefs.speechInputSource == SpeechInputSource.OnDevice -> SpeechEngineUsed.OnDevice
            else -> SpeechEngineUsed.Wyoming
        }
        // Whisper's phantom phrases never become a turn: blank, as if nothing was said (WhisperPhantoms.kt).
        return text?.let { withoutWhisperPhantom(it, prefs.voice4.dropWhisperPhantoms, ::noteDropped) }
    }

    /** Settings picked the speech server: what it can't voice goes to the phone's own voice, never to the gateway. */
    fun speechServerPicked(): Boolean = prefs().speechOutputSource == SpeechOutputSource.SpeechServer

    /** Settings picked This phone where Kokoro can be had: what Kokoro can't voice goes to the phone's own voice (kokoro4). */
    fun phoneVoicePicked(): Boolean = kokoro4PhoneVoicePicked(prefs(), phoneKokoro)

    /** The speech server's address and key, unless it isn't picked, has none, or failed within the last minute. */
    private suspend fun serverAccess(prefs: AppSettings): SpeechServerAccess? =
        if (prefs.speechOutputSource != SpeechOutputSource.SpeechServer || server == null || resting(serverDown)) null
        else serverCredentials?.load()?.takeIf { it.endpoint != null }

    /** [text] voiced by the speech server, whole; null when it isn't picked or it failed. */
    private suspend fun speakOnServer(prefs: AppSettings, text: String): SpokenAudio? {
        val access = serverAccess(prefs) ?: return null
        val engine = server ?: return null
        return attempt(::markServerDown) {
            var rate = 0
            var channels = 1
            val pcm = ByteArrayBuilder()
            var other: SpokenAudio? = null
            engine.synthesize(
                access, text, prefs.voice4.speechServerModel, prefs.voice4.speechServerVoice,
                onStart = { r, c -> rate = r; channels = c },
                onAudio = pcm::add,
                onOther = { bytes, type -> other = SpokenAudio(bytes, type) },
            )
            other ?: if (pcm.size == 0 || rate <= 0) null else SpokenAudio(wav(pcm.bytes(), rate, channels), "audio/wav")
        }.also { if (it == null) markServerDown() }
    }

    private fun markServerDown() {
        serverDown = clock.markNow()
    }

    /** [text] voiced by the Wyoming server as WAV, or null for the gateway to voice it. */
    suspend fun speak(gateway: GatewayUrl?, text: String): SpokenAudio? {
        val prefs = prefs()
        if (prefs.speechOutputSource == SpeechOutputSource.SpeechServer) {
            val audio = speakOnServer(prefs, text)
            lastOutput = if (audio == null) SpeechEngineUsed.Hermes else SpeechEngineUsed.SpeechServer
            return audio
        }
        // This phone's own voice, Kokoro (Engines4PhoneVoice.kt); the gateway where it can't.
        engines4PhoneSpeak(prefs, text, phoneKokoro, phoneLanguages)?.let { lastOutput = SpeechEngineUsed.OnDevice; return it }
        // Kokoro couldn't: the phone's own voice says it, never the gateway (kokoro4).
        if (kokoro4PhoneVoicePicked(prefs, phoneKokoro)) return null.also { lastOutput = SpeechEngineUsed.OnDevice }
        val address = wyomingTts(prefs, gateway)
        val audio = if (address == null) {
            null
        } else {
            attempt(::markTtsDown) {
                var rate = 0
                var channels = 1
                val pcm = ByteArrayBuilder()
                wyoming.synthesize(address, text, prefs.wyomingTtsVoice, onStart = { r, c -> rate = r; channels = c }, onAudio = pcm::add)
                if (pcm.size == 0 || rate <= 0) null else SpokenAudio(wav(pcm.bytes(), rate, channels), "audio/wav")
            }
        }
        lastOutput = if (audio == null) SpeechEngineUsed.Hermes else SpeechEngineUsed.Wyoming
        return audio
    }

    /**
     * A live transcription by the engine picked: the Wyoming server's ([Route.Engine]), none at all where a phone model
     * writes the whole recording down once it ends ([Route.Whole]), or the gateway's ([Route.Gateway]).
     */
    internal suspend fun openLive(
        gateway: GatewayUrl,
        sampleRate: Int,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit,
    ): Route {
        val prefs = prefs()
        return when (prefs.speechInputSource) {
            SpeechInputSource.Hermes -> Route.Gateway
            SpeechInputSource.OnDevice -> {
                val models = onDevice()?.takeIf { it.unsupported() == null && it.installed(prefs.onDeviceSpeechModel) }
                if (models == null) Route.Gateway else Route.Whole
            }
            SpeechInputSource.Wyoming -> {
                val address = wyomingStt(prefs, gateway) ?: return Route.Gateway
                val live = attempt(::markSttDown) {
                    wyoming.live(address, sampleRate, whisperLanguage(prefs), onPartial, onEnd, onFailed = ::markSttDown)
                }
                if (live == null) {
                    Route.Gateway
                } else {
                    // Its final words pass the phantom filter, as a whole recording's do.
                    Route.Engine(PhantomFilteredTranscription(live, { this.prefs().voice4.dropWhisperPhantoms }, ::noteDropped)).also { lastInput = SpeechEngineUsed.Wyoming }
                }
            }
        }
    }

    /** A reply's speech voiced by the Wyoming server or the speech server while it's written, or null for the gateway's. */
    internal suspend fun openSpeech(gateway: GatewayUrl): SpeechStream? {
        val prefs = prefs()
        if (prefs.speechOutputSource == SpeechOutputSource.SpeechServer) {
            val access = serverAccess(prefs) ?: return null
            val engine = server ?: return null
            lastOutput = SpeechEngineUsed.SpeechServer
            return SpeechServerSpeechStream(engine, access, prefs.voice4.speechServerModel, prefs.voice4.speechServerVoice, onFailed = ::markServerDown)
        }
        engines4PhoneStream(prefs, phoneKokoro, phoneLanguages)?.let { lastOutput = SpeechEngineUsed.OnDevice; return it }
        val address = wyomingTts(prefs, gateway) ?: return null
        lastOutput = SpeechEngineUsed.Wyoming
        return WyomingSpeechStream(wyoming, address, prefs.wyomingTtsVoice, onFailed = ::markTtsDown)
    }

    /** Where the picked Wyoming Whisper server is, unless it's not picked or failed within the last minute. */
    private fun wyomingStt(prefs: AppSettings, gateway: GatewayUrl?): WyomingAddress? =
        if (prefs.speechInputSource != SpeechInputSource.Wyoming || resting(sttDown)) null
        else WyomingAddress.resolve(prefs.wyomingSttAddress, gateway, WYOMING_STT_PORT)

    private fun wyomingTts(prefs: AppSettings, gateway: GatewayUrl?): WyomingAddress? =
        if (prefs.speechOutputSource != SpeechOutputSource.Wyoming || resting(ttsDown)) null
        else WyomingAddress.resolve(prefs.wyomingTtsAddress, gateway, WYOMING_TTS_PORT)

    private fun resting(since: TimeMark?): Boolean = since != null && since.elapsedNow() < RETRY_AFTER

    private fun markSttDown() {
        sttDown = clock.markNow()
    }

    private fun markTtsDown() {
        ttsDown = clock.markNow()
    }

    /** Lets Settings' test reach a server that failed a moment ago, rather than wait out the minute. */
    fun retryNow() {
        sttDown = null
        ttsDown = null
        serverDown = null
    }

    private suspend fun <T> attempt(onFailure: () -> Unit, block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        // A timeout of our own is a failure; the caller's cancellation isn't.
        if (e is kotlinx.coroutines.TimeoutCancellationException) {
            onFailure()
            null
        } else {
            throw e
        }
    } catch (_: Exception) {
        onFailure()
        null
    }

    internal sealed interface Route {
        data object Gateway : Route
        data object Whole : Route
        class Engine(val transcription: LiveTranscription) : Route
    }

    companion object {
        /** How long a Wyoming server that failed is left alone, the gateway answering meanwhile. */
        val RETRY_AFTER: Duration = 1.minutes

        /** What the phone's models take. */
        const val ON_DEVICE_RATE = 16_000

        /** The dictation language as Whisper names it (`en` for `en-US`); null, the speaker's language is detected. */
        fun whisperLanguage(prefs: AppSettings): String? =
            prefs.dictationLanguage?.substringBefore('-')?.substringBefore('_')?.lowercase()?.takeIf { it.isNotBlank() }
    }
}

/** [LiveTranscriptions] by the engine Settings picked, the gateway's where that's Hermes or the engine can't. */
class SpeechEngineLiveTranscriptions(private val gateway: LiveTranscriptions, private val engines: SpeechEngines) : LiveTranscriptions {
    override suspend fun open(
        url: GatewayUrl,
        profile: String?,
        sampleRate: Int,
        purpose: LiveTranscriptPurpose,
        onPartial: (String) -> Unit,
        onEnd: () -> Unit,
    ): LiveTranscription? = when (val route = engines.openLive(url, sampleRate, onPartial, onEnd)) {
        SpeechEngines.Route.Gateway -> gateway.open(url, profile, sampleRate, purpose, onPartial, onEnd)
        // The recording goes to the phone's model whole, once it ends.
        SpeechEngines.Route.Whole -> null
        is SpeechEngines.Route.Engine -> route.transcription
    }
}

/** [SpeechStreams] by the engine Settings picked, the gateway's where that's Hermes or the server failed a moment ago. */
class SpeechEngineSpeechStreams(private val gateway: SpeechStreams, private val engines: SpeechEngines) : SpeechStreams {
    override suspend fun open(url: GatewayUrl, profile: String?): SpeechStream? =
        // The speech server picked but out of reach: no stream, and the phone's own voice reads the reply.
        engines.openSpeech(url) ?: if (engines.speechServerPicked() || engines.phoneVoicePicked()) null else gateway.open(url, profile)
}

/**
 * A reply voiced by a Wyoming Piper server while it's written: each finished sentence is synthesized as soon as it's
 * there, and the audio of all of them goes out as one stream, so a player plays them without gaps. A server that fails
 * before any sound sends [SpeechStreamEvent.Fallback], so the reply is voiced the old way; one that fails later ends
 * the speech there.
 */
internal class WyomingSpeechStream(
    private val wyoming: WyomingSpeech,
    private val address: WyomingAddress,
    private val voice: String,
    private val onFailed: () -> Unit,
) : SpeechStream {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val out = Channel<SpeechStreamEvent>(Channel.UNLIMITED)
    private val sentences = Channel<String>(Channel.UNLIMITED)
    private val raw = StringBuilder()
    /** How much of the reply's speakable text has gone to [sentences]. */
    private var queued = 0

    override val events: Flow<SpeechStreamEvent> = out.receiveAsFlow()

    init {
        scope.launch {
            var started = false
            try {
                for (sentence in sentences) {
                    wyoming.synthesize(
                        address,
                        sentence,
                        voice,
                        onStart = { rate, channels -> if (!started) out.trySend(SpeechStreamEvent.Start(rate, channels)).also { started = true } },
                        onAudio = { out.trySend(SpeechStreamEvent.Audio(it)) },
                    )
                }
                out.trySend(SpeechStreamEvent.End)
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                onFailed()
                out.trySend(if (started) SpeechStreamEvent.End else SpeechStreamEvent.Fallback)
            } catch (_: Exception) {
                onFailed()
                out.trySend(if (started) SpeechStreamEvent.End else SpeechStreamEvent.Fallback)
            } finally {
                out.close()
            }
        }
    }

    override suspend fun append(text: String) {
        raw.append(text)
        queue(complete = false)
    }

    override suspend fun finish() {
        queue(complete = true)
        sentences.close()
    }

    override suspend fun close() {
        sentences.close()
        scope.cancel()
        out.close()
    }

    /** Queues the sentences the reply has finished; with [complete], the rest too. */
    private fun queue(complete: Boolean) {
        val speakable = speakableText(raw.toString())
        if (speakable.length <= queued) return
        val rest = speakable.substring(queued)
        val end = if (complete) rest.length else lastSentenceEnd(rest)
        if (end <= 0) return
        for (piece in speechChunks(rest.substring(0, end), maxChars = PIECE_CHARS, firstChars = PIECE_CHARS)) sentences.trySend(piece)
        queued += end
    }

    private companion object {
        /** Piper voices a sentence in a moment; a long one at a time keeps the first sound waiting. */
        const val PIECE_CHARS = 400

        /** Where the last finished sentence in [text] ends (after its stop and the space after it); 0 for none yet. */
        fun lastSentenceEnd(text: String): Int {
            var end = 0
            for (i in 0 until text.length - 1) {
                if (text[i] in ".!?。！？" && text[i + 1].isWhitespace()) end = i + 2
            }
            // A sentence that runs on and on is cut at a space, so the voice doesn't wait for its end.
            if (end == 0 && text.length > PIECE_CHARS) end = text.lastIndexOf(' ', PIECE_CHARS).takeIf { it > 0 }?.plus(1) ?: 0
            return end
        }
    }
}

/** Bytes collected piece by piece. */
internal class ByteArrayBuilder {
    private var buffer = ByteArray(64 * 1024)
    var size = 0
        private set

    fun add(bytes: ByteArray) {
        if (size + bytes.size > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + bytes.size))
        bytes.copyInto(buffer, size)
        size += bytes.size
    }

    fun bytes(): ByteArray = buffer.copyOf(size)
}

/** The app's [SpeechEngines], reading what Settings picked from [settings]; [onDevice] where the phone has models. */
fun speechEngines(settings: dev.hermeskotlin.core.settings.SettingsStore, onDevice: OnDeviceSpeech?, server: SpeechServerSpeech? = null, serverCredentials: SpeechServerCredentials? = null): SpeechEngines =
    SpeechEngines(prefs = { settings.settings.value ?: AppSettings() }, onDevice = { onDevice }, server = server, serverCredentials = serverCredentials)
