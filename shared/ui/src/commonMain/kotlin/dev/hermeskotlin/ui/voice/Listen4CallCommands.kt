package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.voice.VoiceRecorder
import dev.hermeskotlin.wearlink.Listen4CallPhrases
import dev.hermeskotlin.wearlink.Listen4KeywordModel
import dev.hermeskotlin.wearlink.Listen4KeywordSensitivity
import dev.hermeskotlin.wearlink.Listen4KeywordStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlin.concurrent.Volatile

/**
 * Voice-chat commands (listen4, Settings › Voice › Wake phrase, off by default): while you talk in the chained voice
 * chat, the keyword model hears the recording's own audio for "send now", which sends what's been said at once, and
 * "hold on", which keeps the turn open past the next pause so you can think. The phrase itself is taken off what's
 * sent. Only on the recording path (not with the phone's recognizer, nor push to talk), only with the model
 * downloaded; nothing of the audio goes anywhere it wasn't going already. Behaviour after Cockpit Radio's
 * CommandSpotter and HandsFreeTurns (beejsbj/radio, Apache-2.0), rewritten for Luna's voice chat.
 */
internal class Listen4CallCommands(private val model: () -> Listen4KeywordModel? = ::listen4AppKeywordModel) {
    @Volatile private var feed: Channel<ByteArray>? = null

    /** [onAudio], and the same audio to the spotter while a listen is being spotted. */
    fun tap(onAudio: (ByteArray) -> Unit): (ByteArray) -> Unit {
        val to = feed ?: return onAudio
        return { pcm ->
            onAudio(pcm)
            to.trySend(pcm)
        }
    }

    /**
     * Runs [listen] (one listen of the chat), spotting the commands in it while [on], not [held] (push to talk sends
     * with its button) and the model is here. "Hold on" at its end listens again, up to [MAX_HOLDS] times, and joins
     * what was said; "send now" ends the recording via [recorder].
     */
    suspend fun around(on: Boolean, held: Boolean, recorder: VoiceRecorder, listen: suspend () -> Heard?): Heard? {
        if (!on || held) return listen()
        val spotter = runCatching { model()?.takeIf { it.ready() } }.getOrNull() ?: return listen()
        val parts = ArrayList<String>()
        repeat(MAX_HOLDS + 1) {
            val (heard, commands) = spotted(spotter, recorder, listen)
            // Mute dropped it: so is everything held before it.
            if (heard == null) return null
            if (heard is Heard.Broken) return heard
            val words = (heard as? Heard.Words)?.text
            val holding = words != null && Listen4CallPhrases.HOLD_ON in commands && listen4HoldsAtEnd(words)
            val kept = words?.let { listen4WithoutCommands(it, commands) }?.takeIf { it.isNotBlank() }
            if (kept != null) parts += kept
            if (!holding) {
                return when {
                    parts.isNotEmpty() -> Heard.Words(parts.joinToString(" "))
                    // Only a command was said: nothing to send.
                    words != null -> Heard.Silence
                    else -> heard
                }
            }
        }
        return if (parts.isNotEmpty()) Heard.Words(parts.joinToString(" ")) else Heard.Silence
    }

    /** One listen with the spotter fed from its audio; what it heard and the commands spotted. */
    private suspend fun spotted(spotter: Listen4KeywordModel, recorder: VoiceRecorder, listen: suspend () -> Heard?): Pair<Heard?, Set<String>> {
        val stream = runCatching { spotter.open(Listen4CallPhrases.all, Listen4KeywordSensitivity.Normal) }.getOrNull()
            ?: return listen() to emptySet()
        val commands = LinkedHashSet<String>()
        val audio = Channel<ByteArray>(Channel.UNLIMITED)
        return try {
            coroutineScope {
                val reader = launch(Dispatchers.Default) {
                    for (pcm in audio) spot(stream, pcm, commands, recorder)
                    // A phrase said last needs a moment of audio after it before the model is sure.
                    spot(stream, ByteArray(TAIL_BYTES), commands, recorder)
                }
                feed = audio
                val heard = try {
                    listen()
                } finally {
                    feed = null
                    audio.close()
                }
                reader.join()
                heard to commands.toSet()
            }
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun spot(stream: Listen4KeywordStream, pcm: ByteArray, commands: MutableSet<String>, recorder: VoiceRecorder) {
        val samples = FloatArray(pcm.size / 2) { i -> ((pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)).toShort() / 32_768f }
        val phrase = runCatching { stream.accept(samples, samples.size) }.getOrNull() ?: return
        commands += phrase
        if (phrase == Listen4CallPhrases.SEND_NOW) recorder.finish()
    }

    companion object {
        /** "Hold on" keeps a turn open this many times in a row at most. */
        const val MAX_HOLDS = 4

        /** Half a second of silence, 16 kHz 16-bit. */
        private const val TAIL_BYTES = 16_000
    }
}

/** The keyword model this app has, if any (Android `full`, registered by androidApp). */
internal fun listen4AppKeywordModel(): Listen4KeywordModel? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Listen4KeywordModel>() }.getOrNull()

private val LISTEN4_COMMAND_END: Map<String, Regex> = Listen4CallPhrases.all.associateWith { phrase ->
    val words = phrase.split(' ').joinToString("[\\s,.]+")
    Regex("[\\s,.;:!?-]*\\b$words\\b[\\s,.;:!?]*$", RegexOption.IGNORE_CASE)
}

/** [text] with the spotted [commands] taken off its end (the recognizer wrote them down too). */
internal fun listen4WithoutCommands(text: String, commands: Set<String>): String {
    var out = text
    // Twice: "hold on, send now" ends with both.
    repeat(2) {
        for (command in commands) LISTEN4_COMMAND_END[command]?.let { out = out.replace(it, "") }
    }
    return out.trim()
}

/**
 * Whether "hold on" was meant for the turn: the words end with it, or the recognizer missed it altogether. Said in the
 * middle and talked on past, it was a sentence, not a command.
 */
internal fun listen4HoldsAtEnd(words: String): Boolean {
    val end = LISTEN4_COMMAND_END.getValue(Listen4CallPhrases.HOLD_ON)
    if (end.containsMatchIn(words)) return true
    return !Regex("\\bhold[\\s,.]+on\\b", RegexOption.IGNORE_CASE).containsMatchIn(words)
}
