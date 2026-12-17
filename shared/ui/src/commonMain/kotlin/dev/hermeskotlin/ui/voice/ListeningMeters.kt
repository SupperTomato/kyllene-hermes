package dev.hermeskotlin.ui.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile

/** The voice chat's microphone as it listens over the agent and its voice, frame by frame, for the noise meter. */
data class ListeningMeter(
    /** The level now, 0..1, in the levels cutting in is judged in. */
    val level: Float = 0f,
    /** What someone cutting in has to clear now; null while nothing listens for it, or cutting in is off. */
    val bar: Float? = null,
    /** Enough of the room has been heard, with nobody talking and nothing playing, to set the line from it. */
    val roomHeard: Boolean = false,
)

/**
 * The meter of the voice chat running, app-wide: one chat at a time has the microphone ([VoiceChats]), so the voice
 * screen's sliders read the one meter wherever the chat was started. Written on the recorder's thread, read on the
 * main one.
 */
object ListeningMeters {
    private val _meter = MutableStateFlow(ListeningMeter())
    val meter: StateFlow<ListeningMeter> = _meter.asStateFlow()

    @Volatile private var owner: Any? = null
    private val room = RoomNoise(ROOM_FRAMES)

    /** [owner]'s chat started listening over its replies: the room is heard afresh. */
    fun started(owner: Any) {
        this.owner = owner
        room.clear()
        _meter.value = ListeningMeter()
    }

    fun ended(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        _meter.value = ListeningMeter(roomHeard = _meter.value.roomHeard)
    }

    /** One frame of [owner]'s microphone; [quiet] when nobody talks and nothing plays, so it's the room's. */
    fun frame(owner: Any, level: Float, bar: Float?, quiet: Boolean) {
        if (this.owner !== owner) return
        if (quiet) room.add(level)
        _meter.value = ListeningMeter(level, bar, roomHeard = room.size >= ROOM_ENOUGH_FRAMES)
    }

    /**
     * A noise line just over the room as it's been heard lately: its loud moments, not its average, since those are
     * what cut in. Null until enough of it has been heard with nobody talking and nothing playing.
     */
    fun lineFromRoom(): Float? = noiseLineFrom(room.levels())

    private const val ROOM_FRAMES = 150
    internal const val ROOM_ENOUGH_FRAMES = 75
}

/** The line [heard] room levels ask for: just over their loud moments; null with too few of them. */
internal fun noiseLineFrom(heard: FloatArray): Float? {
    if (heard.size < ListeningMeters.ROOM_ENOUGH_FRAMES) return null
    heard.sort()
    val loud = heard[(heard.size * ROOM_LOUD_PERCENTILE).toInt().coerceAtMost(heard.lastIndex)]
    return (loud * LINE_HEADROOM).coerceIn(MIN_LINE, MAX_LINE)
}

private const val ROOM_LOUD_PERCENTILE = 0.95f
/** How far over the room's loud moments the line goes, so the noise doesn't reach it but a raised voice does. */
private const val LINE_HEADROOM = 1.5f
private const val MIN_LINE = 0.03f
private const val MAX_LINE = 0.9f

/** The last [capacity] levels heard. Written frame by frame on the recorder's thread and read on a tap. */
private class RoomNoise(private val capacity: Int) {
    private val levels = FloatArray(capacity)
    private var next = 0

    @Volatile var size = 0
        private set

    fun add(level: Float) {
        levels[next] = level
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    fun clear() {
        next = 0
        size = 0
    }

    /** A copy of what's held, in no particular order. */
    fun levels(): FloatArray = levels.copyOf(size)
}
