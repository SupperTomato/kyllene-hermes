package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.getString
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.ClipPosition
import dev.hermeskotlin.core.voice.ClipTransport
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.speechChunks
import dev.hermeskotlin.wearlink.spokenSentences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

/**
 * Where Read aloud is, for its player under the chat (ReadAloudMiniPlayer.kt): the reply's [lines] and the one being
 * read ([line]), how far through it is ([positionMs] of [durationMs], the length estimated until every piece has played),
 * and the [speed]. [canSeek] and [canSpeed] say what the platform's player can do.
 */
data class ReadAloudProgress(
    val key: String? = null,
    val lines: List<String> = emptyList(),
    val line: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val canSeek: Boolean = false,
    val canSpeed: Boolean = false,
) {
    val fraction: Float get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

/** A move asked of the reading: by [deltaMs], to a [fraction] of the way, or a line back or on. */
internal sealed interface ReadAloudJump {
    data class By(val deltaMs: Long) : ReadAloudJump
    data class To(val fraction: Float) : ReadAloudJump
    data class Line(val delta: Int) : ReadAloudJump
}

/** Where a jump lands: inside the clip playing ([InClip]), or [piece] from [offsetMs] in. */
internal sealed interface ReadAloudTarget {
    data class InClip(val positionMs: Long) : ReadAloudTarget
    data class Piece(val piece: Int, val offsetMs: Long) : ReadAloudTarget
}

/**
 * The pieces of one reply read aloud and what's known of their lengths, for working out where a jump lands. Pure, so
 * it's tested without a player. [pieces] are the gateway's speech pieces in order; [durations] fill in as they play.
 */
internal class ReadAloudTimeline(val pieces: List<String>) {
    val durations = LongArray(pieces.size) { -1 }
    /** Each piece's lines (its sentences), and where they start in [lines]. */
    val pieceLines: List<List<String>> = pieces.map { piece -> spokenSentences(piece).ifEmpty { listOf(piece) } }
    val lines: List<String> = pieceLines.flatten()
    private val lineStarts: IntArray = IntArray(pieces.size).also { starts ->
        var at = 0
        pieceLines.forEachIndexed { i, l -> starts[i] = at; at += l.size }
    }

    /** Milliseconds per weighted character, from what has played; a usual voice's until then. */
    private fun msPerChar(): Double {
        var ms = 0L
        var chars = 0
        pieces.indices.filter { durations[it] > 0 }.forEach { ms += durations[it]; chars += weight(pieces[it]) }
        return if (chars > 0 && ms > 0) ms.toDouble() / chars else DEFAULT_MS_PER_CHAR
    }

    /** How long [i] is or is likely to be. */
    fun lengthOf(i: Int): Long = durations[i].takeIf { it > 0 } ?: (weight(pieces[i]) * msPerChar()).toLong()

    fun total(): Long = pieces.indices.sumOf { lengthOf(it) }

    fun startOf(i: Int): Long = (0 until i).sumOf { lengthOf(it) }

    /** The line being read [positionMs] into piece [i]: by how far its text is through, weighted by characters. */
    fun lineAt(i: Int, positionMs: Long): Int {
        val inPiece = pieceLines[i]
        val length = lengthOf(i).coerceAtLeast(1)
        val target = (positionMs.coerceIn(0, length).toDouble() / length) * inPiece.sumOf { weight(it) }
        var at = 0.0
        inPiece.forEachIndexed { k, line ->
            at += weight(line)
            if (target < at) return lineStarts[i] + k
        }
        return lineStarts[i] + inPiece.lastIndex
    }

    /** Where line [line] starts: its piece and how far in. */
    fun lineStart(line: Int): ReadAloudTarget.Piece {
        val target = line.coerceIn(0, lines.lastIndex.coerceAtLeast(0))
        val piece = lineStarts.indices.last { lineStarts[it] <= target }
        val inPiece = pieceLines[piece]
        val before = inPiece.take(target - lineStarts[piece]).sumOf { weight(it) }
        val all = inPiece.sumOf { weight(it) }.coerceAtLeast(1)
        return ReadAloudTarget.Piece(piece, if (durations[piece] > 0) durations[piece] * before / all else 0)
    }

    /** Where [jump] lands from piece [i], [position] into it (null: not known, a player that can't tell). */
    fun resolve(jump: ReadAloudJump, i: Int, position: ClipPosition?): ReadAloudTarget = when (jump) {
        is ReadAloudJump.By -> by(jump.deltaMs, i, position)
        is ReadAloudJump.To -> to(jump.fraction, i, position)
        is ReadAloudJump.Line -> {
            val now = if (position != null) lineAt(i, position.positionMs) else lineStarts[i]
            val target = now + jump.delta
            if (target >= lines.size) ReadAloudTarget.Piece(pieces.size, 0) else lineStart(target).let {
                if (it.piece == i && position != null) ReadAloudTarget.InClip(it.offsetMs) else it
            }
        }
    }

    private fun by(delta: Long, i: Int, position: ClipPosition?): ReadAloudTarget {
        if (position == null) {
            // Nothing known inside the piece: a piece back or on.
            return if (delta < 0) ReadAloudTarget.Piece((i - 1).coerceAtLeast(0), 0) else ReadAloudTarget.Piece(i + 1, 0)
        }
        durations[i] = position.durationMs
        val t = position.positionMs + delta
        return when {
            t in 0 until position.durationMs -> ReadAloudTarget.InClip(t)
            t < 0 && i == 0 -> ReadAloudTarget.InClip(0)
            t < 0 -> {
                val before = lengthOf(i - 1)
                ReadAloudTarget.Piece(i - 1, if (durations[i - 1] > 0) (before + t).coerceAtLeast(0) else 0)
            }
            else -> ReadAloudTarget.Piece(i + 1, if (i + 1 < pieces.size && durations[i + 1] > 0) (t - position.durationMs).coerceAtMost(durations[i + 1] - 1) else 0)
        }
    }

    private fun to(fraction: Float, i: Int, position: ClipPosition?): ReadAloudTarget {
        position?.let { durations[i] = it.durationMs }
        val wanted = (total() * fraction.coerceIn(0f, 1f)).toLong()
        var start = 0L
        for (k in pieces.indices) {
            val length = lengthOf(k)
            if (wanted < start + length || k == pieces.lastIndex) {
                val offset = (wanted - start).coerceIn(0, (length - 1).coerceAtLeast(0))
                if (k == i && position != null) return ReadAloudTarget.InClip(offset)
                return ReadAloudTarget.Piece(k, if (durations[k] > 0) offset else 0)
            }
            start += length
        }
        return ReadAloudTarget.Piece(i, 0)
    }

    companion object {
        /** About how long a voice takes per character of Latin text; a Chinese or Japanese character counts thrice. */
        const val DEFAULT_MS_PER_CHAR = 65.0

        fun weight(text: String): Int = text.sumOf { c -> if (c in '\u3000'..'\u9FFF' || c in '\uAC00'..'\uD7AF' || c in '\uF900'..'\uFAFF') 3.toInt() else 1.toInt() }
    }
}

/**
 * Read aloud's player: reads a reply piece by piece in the gateway's voice (made once, kept in [voices] so going back
 * plays the same take), the next one made while this one plays, and takes jumps meanwhile ([skipBy], [seekTo],
 * [skipLines]) and a speed. A platform whose player can seek ([ClipTransport]) moves within a piece; any other moves
 * a piece at a time. What the gateway can't voice goes to [onDevice] from where it stopped.
 */
class ReadAloudPlayback internal constructor(
    private val audio: AudioApi,
    private val player: SpeechPlayer,
    private val voices: ReadAloudVoices,
    private val output: VoiceOutputLine,
    private val playing: MutableStateFlow<Boolean>,
) {
    private val transport: ClipTransport? get() = player as? ClipTransport
    private val _progress = MutableStateFlow(ReadAloudProgress())
    val progress: StateFlow<ReadAloudProgress> = _progress.asStateFlow()
    private val jumps = Channel<ReadAloudJump>(Channel.CONFLATED)
    @Volatile private var speed = 1f

    fun skipBy(deltaMs: Long) {
        if (_progress.value.key != null) jumps.trySend(ReadAloudJump.By(deltaMs))
    }

    fun seekTo(fraction: Float) {
        if (_progress.value.key != null) jumps.trySend(ReadAloudJump.To(fraction))
    }

    fun skipLines(delta: Int) {
        if (_progress.value.key != null) jumps.trySend(ReadAloudJump.Line(delta))
    }

    /** Plays at [value] from now on; false when the player can't, so the caller keeps the old one. */
    fun setSpeed(value: Float): Boolean {
        speed = value
        val reading = _progress.value.key != null
        val took = !reading || transport?.setClipSpeed(value) == true
        _progress.update { it.copy(speed = value) }
        return took
    }

    /**
     * Reads [text] (reply [key]) to its end, or until cancelled. Returns true when all of it was heard. [onError] hears
     * what went wrong; [onDevice] says the rest from a piece on when the gateway couldn't voice it (true if it did).
     */
    internal suspend fun read(
        key: String,
        text: String,
        gateway: GatewayUrl,
        profile: String?,
        keptAs: String,
        startSpeed: Float,
        onError: (String) -> Unit,
        onDevice: (suspend (rest: String, why: String) -> Boolean)?,
        /** Which pieces the phone's voice reads instead (ones in a language the gateway's voice can't speak). */
        route: ReadAloudRoute? = null,
    ): Boolean = coroutineScope {
        val routed = route?.pieces(text) ?: readAloudPieces(text).map { it to false }
        val onPhone = routed.map { it.second }
        val timeline = ReadAloudTimeline(routed.map { it.first })
        if (timeline.pieces.isEmpty()) return@coroutineScope true
        while (jumps.tryReceive().isSuccess) Unit
        speed = startSpeed
        val clips = transport
        val canSpeed = clips?.setClipSpeed(startSpeed) == true
        _progress.value = ReadAloudProgress(key, timeline.lines, 0, 0, timeline.total(), startSpeed, canSeek = clips != null, canSpeed = canSpeed)
        val made = HashMap<Int, Deferred<ApiResult<SpokenAudio>>>()
        fun make(i: Int): Deferred<ApiResult<SpokenAudio>> = made.getOrPut(i) {
            async {
                val piece = timeline.pieces[i]
                voices.piece(keptAs, piece)?.let { ApiResult.Success(it) } ?: audio.speak(gateway, piece, profile).also { result ->
                    if (result is ApiResult.Success) voices.keep(keptAs, piece, result.value)
                }
            }
        }
        output.startClips()
        var whole = false
        var i = 0
        var startAt = 0L
        try {
            while (i < timeline.pieces.size) {
                if (onPhone[i] && onDevice != null) {
                    // In a language the gateway's voice can't speak: the phone's voice for it says it.
                    publish(timeline, i, null)
                    playing.value = true
                    val said = try { onDevice(timeline.pieces[i], "") } finally { playing.value = false }
                    if (!said) onError(getString(Res.string.voice_error_voice_reply))
                    i++
                    continue
                }
                val result = make(i).await()
                if (result !is ApiResult.Success) {
                    val why = kokoro4Why(result.errorMessage) ?: getString(Res.string.voice_error_voice_reply)
                    val rest = timeline.pieces.drop(i).joinToString(" ")
                    val said = onDevice?.invoke(rest, why) ?: false
                    if (!said) onError(why)
                    whole = said
                    return@coroutineScope whole
                }
                // The next piece is made while this one plays; pieces further on, only when they're near.
                if (i + 1 < timeline.pieces.size && !onPhone[i + 1]) make(i + 1)
                made.keys.filter { it < i - 1 || it > i + 1 }.forEach { made.remove(it)?.cancel() }
                if (startAt > 0) clips?.startNextClipAt(startAt)
                startAt = 0
                val target = playPiece(timeline, i, result.value, onError)
                when (target) {
                    null -> i++
                    else -> {
                        i = target.piece
                        startAt = target.offsetMs
                    }
                }
                publish(timeline, i.coerceAtMost(timeline.pieces.lastIndex), null)
            }
            whole = true
            whole
        } finally {
            output.end(whole, text)
            clips?.setClipSpeed(1f)
            made.values.forEach { it.cancel() }
            _progress.value = ReadAloudProgress(speed = speed)
        }
    }

    /** Plays piece [i] to its end (null), or until a jump lands outside it (where to). */
    private suspend fun playPiece(timeline: ReadAloudTimeline, i: Int, clip: SpokenAudio, onError: (String) -> Unit): ReadAloudTarget.Piece? = coroutineScope {
        val play = launch {
            try {
                playing.value = true
                output.sound(true)
                player.play(output.clip(clip))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.message ?: getString(Res.string.voice_error_play_reply))
            } finally {
                output.sound(false)
                playing.value = false
            }
        }
        val watch = launch {
            while (true) {
                val at = transport?.clipPosition()
                if (at != null && at.durationMs > 0) timeline.durations[i] = at.durationMs
                publish(timeline, i, at)
                delay(POLL_MS)
            }
        }
        var landed: ReadAloudTarget.Piece? = null
        while (play.isActive) {
            val jump = select<ReadAloudJump?> {
                play.onJoin { null }
                jumps.onReceive { it }
            } ?: break
            when (val target = timeline.resolve(jump, i, transport?.clipPosition())) {
                is ReadAloudTarget.InClip -> transport?.seekClip(target.positionMs)
                is ReadAloudTarget.Piece -> {
                    landed = target
                    play.cancel()
                }
            }
        }
        play.join()
        watch.cancel()
        landed
    }

    private fun publish(timeline: ReadAloudTimeline, i: Int, at: ClipPosition?) {
        val inPiece = at?.positionMs ?: 0
        _progress.update {
            if (it.key == null) it else it.copy(
                line = timeline.lineAt(i, inPiece),
                positionMs = timeline.startOf(i) + inPiece,
                durationMs = timeline.total(),
            )
        }
    }

    private companion object {
        const val POLL_MS = 200L
    }
}

/** Cuts a reply into its pieces, each with whether the phone's own voice reads it rather than the gateway's. */
fun interface ReadAloudRoute {
    fun pieces(text: String): List<Pair<String, Boolean>>
}

/**
 * The route for a gateway voice that speaks only [spoken] languages: each run of sentences in another language goes to
 * the phone's voice; the rest is cut as usual. [preferred] are the phone's languages, for telling them apart.
 */
internal fun readAloudRouteFor(preferred: List<String>, speaks: (String?) -> Boolean): ReadAloudRoute = ReadAloudRoute { text ->
    val runs = mutableListOf<Pair<StringBuilder, Boolean>>()
    for (phrase in dev.hermeskotlin.wearlink.planSpokenPhrases(text, preferred, dev.hermeskotlin.wearlink.SpokenLanguageMode.Sentence)) {
        val phone = !speaks(phrase.language)
        if (runs.isNotEmpty() && runs.last().second == phone) {
            val run = runs.last().first
            // Chinese and Japanese sentences follow one another without a space.
            if (run.isNotEmpty() && run.last() !in WIDE_STOPS) run.append(' ')
            run.append(phrase.text)
        } else {
            runs += StringBuilder(phrase.text) to phone
        }
    }
    runs.flatMap { (run, phone) -> readAloudPieces(run.toString()).map { it to phone } }
}

/**
 * A reply cut for Read aloud: [speechChunks]' pieces, the first one short so it starts soon, the rest growing more
 * slowly than a voice chat's so a jump back has a piece near where it wants to be.
 */
internal fun readAloudPieces(text: String): List<String> = speechChunks(text, maxChars = 600, firstChars = 160, growth = 2.0)

/** Sentence ends after which no space is written. */
private const val WIDE_STOPS = "。！？；…"
