package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechOutputSource
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpeechStream
import dev.hermeskotlin.core.voice.SpeechStreamEvent
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceOutput3Services
import dev.hermeskotlin.core.voice.speakableText
import dev.hermeskotlin.core.voice.wav
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/*
 * The on-phone call voice (round 4, engines4): Settings › Voice › Engines › Who voices replies › This phone
 * ([SpeechOutputSource.OnPhone]). Replies in a voice chat (and Read aloud) are spoken by Kokoro on the phone, the pack
 * Settings › Voice › Read aloud › Voices downloads on a tap (pinned to a commit, every file checked), without the
 * gateway's text-to-speech. Kokoro reads English and Mandarin; anything else, a phone without the pack, or a pack that
 * fails, is voiced by the phone's own voice (kokoro4: Kokoro4PhoneVoice.kt), never the gateway's.
 *
 * A fork's codex/phonon-zoey branch (a70e322cf, MIT) did this with the Phonon runtime and its Zoey voice. Phonon has no
 * Android build to ship (its native library must be compiled with Rust for the APK), so the phone's voice here is the
 * Kokoro pack Luna already runs with sherpa-onnx; the routing is the branch's: call speech made on the phone in
 * sentence pieces and played through the app's own player, cancelled with the call.
 */

/** Pieces of [text] in the language Kokoro reads them in ("en" or "zh"); null when part of it is in neither. */
fun engines4KokoroPhrases(text: String): List<Pair<String, String>>? {
    val phrases = ArrayList<Pair<String, String>>()
    val current = StringBuilder()
    var language: String? = null
    for (char in text) {
        val kind = when {
            char.isCjk() -> "zh"
            char.isLetter() && !char.isLatin() -> return null
            char.isLetter() -> "en"
            else -> null
        }
        if (kind != null && language != null && kind != language && current.isNotBlank()) {
            phrases += current.toString().trim() to language
            current.clear()
        }
        if (kind != null) language = kind
        current.append(char)
    }
    if (current.isNotBlank() && language != null) phrases += current.toString().trim() to language
    return phrases.filter { it.first.any(Char::isLetterOrDigit) }
}

private fun Char.isCjk(): Boolean = code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF
private fun Char.isLatin(): Boolean = code < 0x0250 || code in 0x1E00..0x1EFF

/** Kokoro on this phone, ready to speak: picked, downloaded, and able to run here. Null otherwise. */
internal fun engines4PhoneKokoro(prefs: AppSettings, kokoro: () -> KokoroVoice? = { VoiceOutput3Services.kokoro() }): KokoroVoice? {
    if (prefs.speechOutputSource != SpeechOutputSource.OnPhone) return null
    val voice = runCatching(kokoro).getOrNull() ?: return null
    return voice.takeIf { it.unsupported() == null && it.state.value == KokoroState.Installed }
}

/** [text] spoken by Kokoro as WAV, or null for the phone's own voice to say it ([SpeechEngines.speak]). */
internal suspend fun engines4PhoneSpeak(
    prefs: AppSettings,
    text: String,
    kokoro: () -> KokoroVoice? = { VoiceOutput3Services.kokoro() },
    detect: suspend (List<String>) -> List<String?> = ::kokoro4DeviceLanguages,
): SpokenAudio? {
    val voice = engines4PhoneKokoro(prefs, kokoro) ?: return null
    val speakable = speakableText(text)
    val phrases = engines4KokoroPhrases(speakable)?.takeIf { it.isNotEmpty() } ?: return null
    // A reply in Latin letters may still be German or French: the phone's voice for that language reads it.
    if (!kokoro4KokoroReads(speakable, detect)) return null
    val taken = Engines4PcmTaker()
    val spoke = try {
        voice.speak(phrases, taken, 1f) { language -> engines4Speaker(prefs, language) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
    return if (spoke) taken.audio() else null
}

/** A reply voiced by Kokoro sentence by sentence while it's written, or null for none ([SpeechEngines.openSpeech]). */
internal fun engines4PhoneStream(
    prefs: AppSettings,
    kokoro: () -> KokoroVoice? = { VoiceOutput3Services.kokoro() },
    detect: suspend (List<String>) -> List<String?> = ::kokoro4DeviceLanguages,
): SpeechStream? {
    val voice = engines4PhoneKokoro(prefs, kokoro) ?: return null
    return Engines4PhoneSpeechStream(voice, detect) { language -> engines4Speaker(prefs, language) }
}

private fun engines4Speaker(prefs: AppSettings, language: String): Int =
    if (language == "zh") prefs.voiceOutput3Phone.kokoroChineseVoice else prefs.voiceOutput3Phone.kokoroEnglishVoice

/** A [SpeechPlayer] that keeps what Kokoro would have played, for a WAV of it. */
internal class Engines4PcmTaker : SpeechPlayer {
    private var rate = 0
    private var channels = 1
    private val pcm = ByteArrayBuilder()

    override suspend fun play(audio: SpokenAudio) = Unit

    override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
        rate = sampleRate
        this.channels = channels
        for (chunk in chunks) pcm.add(chunk)
    }

    fun audio(): SpokenAudio? = pcm()?.let { (sampleRate, bytes) -> SpokenAudio(wav(bytes, sampleRate, channels), "audio/wav") }

    /** The rate and the PCM taken; null for none. */
    fun pcm(): Pair<Int, ByteArray>? = if (rate <= 0 || pcm.size == 0) null else rate to pcm.bytes()
}

/**
 * A reply voiced by Kokoro while it's written: each finished sentence is made as soon as it's there and all of them go
 * out as one stream, as the Wyoming stream does. Nothing made before a failure: [SpeechStreamEvent.Fallback], and the
 * finished reply is read the other way (Kokoro piece by piece, the phone's own voice for the rest); a sentence Kokoro
 * can't read (another language) is left out once speech has started.
 */
internal class Engines4PhoneSpeechStream(
    private val voice: KokoroVoice,
    private val detect: suspend (List<String>) -> List<String?> = { texts -> texts.map { null } },
    private val speaker: (String) -> Int,
) : SpeechStream {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val out = Channel<SpeechStreamEvent>(Channel.UNLIMITED)
    private val sentences = Channel<String>(Channel.UNLIMITED)
    private val raw = StringBuilder()
    private var queued = 0

    override val events: Flow<SpeechStreamEvent> = out.receiveAsFlow()

    init {
        scope.launch {
            var started = false
            try {
                for (sentence in sentences) {
                    val phrases = engines4KokoroPhrases(sentence)?.takeIf { kokoro4KokoroReads(sentence, detect) }
                    if (phrases == null) {
                        // Not a language Kokoro reads: before any sound, the whole reply is read the other way.
                        if (!started) {
                            out.trySend(SpeechStreamEvent.Fallback)
                            return@launch
                        }
                        continue
                    }
                    if (phrases.isEmpty()) continue
                    val taken = Engines4PcmTaker()
                    if (!voice.speak(phrases, taken, 1f, speaker)) error("Kokoro couldn't speak.")
                    val audio = taken.pcm() ?: continue
                    if (!started) {
                        out.trySend(SpeechStreamEvent.Start(audio.first, 1))
                        started = true
                    }
                    out.trySend(SpeechStreamEvent.Audio(audio.second))
                }
                out.trySend(SpeechStreamEvent.End)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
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

    private fun queue(complete: Boolean) {
        val speakable = speakableText(raw.toString())
        if (speakable.length <= queued) return
        val rest = speakable.substring(queued)
        val end = if (complete) rest.length else lastSentenceEnd(rest)
        if (end <= 0) return
        rest.substring(0, end).trim().takeIf { it.isNotEmpty() }?.let { sentences.trySend(it) }
        queued += end
    }

    private companion object {
        const val PIECE_CHARS = 300

        fun lastSentenceEnd(text: String): Int {
            var end = 0
            for (i in 0 until text.length - 1) {
                if (text[i] in ".!?。！？" && text[i + 1].isWhitespace()) end = i + 2
            }
            // Chinese runs on without spaces: a full stop ends a sentence there too.
            if (end == 0) for (i in text.indices) if (text[i] in "。！？") end = i + 1
            if (end == 0 && text.length > PIECE_CHARS) end = text.lastIndexOf(' ', PIECE_CHARS).takeIf { it > 0 }?.plus(1) ?: 0
            return end
        }
    }
}
