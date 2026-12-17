package dev.hermeskotlin.wearlink

/*
 * A Bluetooth voice pendant (R3-36-1): a clip-on device speaking the Omi BLE audio protocol (an Omi pendant, or an
 * M5StickC flashed as a "Hermes Buddy"), as Quarkex/hermes-buddy-app reads it (no licence: reimplemented from what its
 * protocol file says). The phone keeps a Bluetooth LE link to it; audio arrives in numbered packets, button presses and
 * the battery as notifications, and the phone writes the reply and the agent's status to its screen. Only what's said
 * between a press and its release is kept: the rest of the stream is dropped as it comes.
 */

/** The pendant's GATT services and characteristics, by UUID. */
object Wear3PendantUuids {
    /** Omi's audio service: [AUDIO_DATA] notifies packets, [AUDIO_CODEC] reads which codec they're in. */
    const val AUDIO_SERVICE = "19b10000-e8f2-537e-4f6c-d104768a1214"
    const val AUDIO_DATA = "19b10001-e8f2-537e-4f6c-d104768a1214"
    const val AUDIO_CODEC = "19b10002-e8f2-537e-4f6c-d104768a1214"

    /** Omi's button service: [BUTTON_TRIGGER] notifies each press ([Wear3PendantButton]). */
    const val BUTTON_SERVICE = "23ba7924-0000-1000-7450-346eac492e92"
    const val BUTTON_TRIGGER = "23ba7925-0000-1000-7450-346eac492e92"

    /** The standard battery service: [BATTERY_LEVEL] reads and notifies 0..100. */
    const val BATTERY_SERVICE = "0000180f-0000-1000-8000-00805f9b34fb"
    const val BATTERY_LEVEL = "00002a19-0000-1000-8000-00805f9b34fb"

    /** Hermes Buddy's extension: the phone writes text and status to [TEXT_RX] (the device's receive side). */
    const val HERMES_SERVICE = "48455200-4d45-5300-4255-444459000000"
    const val TEXT_RX = "48455200-4d45-5300-5458-545f52580000"
    const val TEXT_TX = "48455200-4d45-5300-5458-545f54580000"
    const val STATUS = "48455200-4d45-5300-5354-415455530000"

    /** The standard descriptor that turns a characteristic's notifications on. */
    const val CLIENT_CONFIG = "00002902-0000-1000-8000-00805f9b34fb"
}

/** How the pendant's audio is coded, by the id its codec characteristic reads. */
enum class Wear3PendantCodec(val id: Int, val sampleRate: Int, val opus: Boolean) {
    Pcm16k(0, 16_000, false),
    Pcm8k(1, 8_000, false),
    Opus(20, 16_000, true),
    OpusFs320(21, 16_000, true),
    ;

    companion object {
        /** The codec [id] names; Hermes Buddy's ids 10 and 11 (Opus CBR and VBR) are Opus at 16 kHz too. Null for one this doesn't read. */
        fun of(id: Int): Wear3PendantCodec? = entries.firstOrNull { it.id == id } ?: if (id == 10 || id == 11) Opus else null
    }
}

/** One audio notification: its packet [index] (16 bits, wrapping), the [sub] part within it, and the [data]. */
class Wear3PendantPacket(val index: Int, val sub: Int, val data: ByteArray) {
    companion object {
        /** `[index low][index high][sub][data…]`; null for one too short to be a packet. */
        fun parse(bytes: ByteArray): Wear3PendantPacket? {
            if (bytes.size < 4) return null
            val index = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
            return Wear3PendantPacket(index, bytes[2].toInt() and 0xFF, bytes.copyOfRange(3, bytes.size))
        }
    }
}

/**
 * Puts a recording's packets back in the order they were sent (they can overtake each other) and joins the parts of
 * one packet. Each frame goes to [deliver] once all before it have; one that never comes holds the rest for at most
 * [maxWaiting] later packets, then is given up. Packet numbers wrap at 65 536. Not thread-safe.
 */
class Wear3PendantOrder(private val maxWaiting: Int = 32, private val deliver: (ByteArray) -> Unit) {
    private var next: Int? = null
    private val early = mutableMapOf<Int, MutableList<Pair<Int, ByteArray>>>()

    fun add(packet: Wear3PendantPacket) {
        val expected = next ?: packet.index.also { next = it }
        // Behind what was already passed on (a late duplicate): dropped.
        if (distance(expected, packet.index) >= HALF) return
        early.getOrPut(packet.index) { mutableListOf() }.add(packet.sub to packet.data)
        drain(complete = false)
        while (early.size > maxWaiting) skip()
    }

    /** The recording ended: what's still waiting goes on, gaps and all, in order. */
    fun finish() {
        while (early.isNotEmpty()) skip()
    }

    private fun skip() {
        val start = next ?: return
        // The nearest packet still waiting, past the gap.
        val nearest = early.keys.minByOrNull { distance(start, it) } ?: return
        next = nearest
        drain(complete = true)
    }

    private fun drain(complete: Boolean) {
        while (true) {
            val at = next ?: return
            val parts = early[at] ?: return
            // A packet's later parts may still be on their way: the next packet arriving says it's whole.
            if (!complete && early[(at + 1) and 0xFFFF] == null) return
            early.remove(at)
            deliver(joined(parts))
            next = (at + 1) and 0xFFFF
        }
    }

    private fun joined(parts: List<Pair<Int, ByteArray>>): ByteArray {
        val sorted = parts.sortedBy { it.first }
        val out = ByteArray(sorted.sumOf { it.second.size })
        var at = 0
        for ((_, bytes) in sorted) {
            bytes.copyInto(out, at)
            at += bytes.size
        }
        return out
    }

    private fun distance(from: Int, to: Int) = (to - from) and 0xFFFF

    private companion object {
        const val HALF = 0x8000
    }
}

/** What a button notification says: Omi's codes. */
enum class Wear3PendantButton {
    SingleTap, DoubleTap, LongPress, Pressed, Released;

    companion object {
        /** The press a notification's first byte (or little-endian int) names; null for one unknown. */
        fun of(bytes: ByteArray): Wear3PendantButton? = when (bytes.firstOrNull()?.toInt()?.and(0xFF)) {
            1 -> SingleTap
            2 -> DoubleTap
            3 -> LongPress
            4 -> Pressed
            5 -> Released
            else -> null
        }
    }
}

/** What a button press does to the recording. */
enum class Wear3PendantCapture { Start, Send, Cancel, Nothing }

/**
 * Push to talk on the pendant: holding the button ([Wear3PendantButton.Pressed] … [Wear3PendantButton.Released])
 * records what's said and sends it; a single tap starts, and the next one sends; a double tap drops a recording.
 */
fun wear3PendantCapture(button: Wear3PendantButton, recording: Boolean): Wear3PendantCapture = when (button) {
    Wear3PendantButton.Pressed -> if (recording) Wear3PendantCapture.Nothing else Wear3PendantCapture.Start
    Wear3PendantButton.Released -> if (recording) Wear3PendantCapture.Send else Wear3PendantCapture.Nothing
    Wear3PendantButton.SingleTap -> if (recording) Wear3PendantCapture.Send else Wear3PendantCapture.Start
    Wear3PendantButton.DoubleTap -> if (recording) Wear3PendantCapture.Cancel else Wear3PendantCapture.Nothing
    Wear3PendantButton.LongPress -> Wear3PendantCapture.Nothing
}

/** What the pendant's screen is told about the agent, as Hermes Buddy's firmware reads it (`STATUS:<word>`). */
enum class Wear3PendantStatus(val word: String) {
    Idle("idle"), Listening("listening"), Thinking("thinking"), Ready("ready"), NoServer("no_server"), Error("error");

    /** The message written for it. */
    fun message(): ByteArray = "STATUS:$word".encodeToByteArray()

    companion object {
        /** Where a watch turn's [phase] leaves the pendant's screen. */
        fun of(phase: ReplyPhase): Wear3PendantStatus = when (phase) {
            ReplyPhase.Transcribing, ReplyPhase.Sending, ReplyPhase.Working, ReplyPhase.WaitingOnPhone -> Thinking
            ReplyPhase.Done -> Ready
            ReplyPhase.Failed -> Error
        }
    }
}

/**
 * [text] for the pendant's screen, in writes of at most [maxBytes] UTF-8 bytes each, never cutting a character; at
 * most [maxTotal] bytes of it, with an ellipsis where it was cut.
 */
fun wear3PendantTextWrites(text: String, maxBytes: Int, maxTotal: Int = 1_000): List<ByteArray> {
    require(maxBytes >= 4)
    val clipped = clipUtf8(text.trim(), maxTotal)
    val writes = mutableListOf<ByteArray>()
    val current = StringBuilder()
    var size = 0
    var i = 0
    while (i < clipped.length) {
        val end = if (clipped[i].isHighSurrogate() && i + 1 < clipped.length) i + 2 else i + 1
        val piece = clipped.substring(i, end)
        val bytes = piece.encodeToByteArray().size
        if (size + bytes > maxBytes) {
            writes += current.toString().encodeToByteArray()
            current.clear()
            size = 0
        }
        current.append(piece)
        size += bytes
        i = end
    }
    if (current.isNotEmpty()) writes += current.toString().encodeToByteArray()
    return writes
}

/** The battery level a notification or read says, 0..100; null for none. */
fun wear3PendantBattery(bytes: ByteArray): Int? = bytes.firstOrNull()?.toInt()?.and(0xFF)?.takeIf { it in 0..100 }

/** A pendant's node in the watch relay, told apart from a watch's by its prefix. */
object Wear3PendantNodes {
    const val PREFIX = "pendant:"

    fun of(address: String): String = PREFIX + address

    fun isPendant(node: String): Boolean = node.startsWith(PREFIX)
}
