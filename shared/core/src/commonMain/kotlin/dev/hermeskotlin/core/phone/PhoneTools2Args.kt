package dev.hermeskotlin.core.phone

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The agent's arguments for the round-2 phone tools (music, camera, recording, sensors, notifications), checked the
 * same way on every platform. Each throws a [PhoneToolException] the agent reads when an argument is wrong.
 */

/** `phone_music`: what to play, or which key to press for what plays now. */
data class MusicRequest(
    val action: Action,
    val query: String? = null,
    val kind: Kind? = null,
    val artist: String? = null,
    /** Spotify when asked for by name; otherwise whichever music app Android picks. */
    val spotify: Boolean = false,
) {
    enum class Action(val wire: String) { Play("play"), Search("search"), Pause("pause"), Resume("resume"), Next("next"), Previous("previous") }

    enum class Kind(val wire: String) { Song("song"), Artist("artist"), Album("album"), Playlist("playlist"), Genre("genre") }

    /** Starts or opens something, rather than pressing a key for what plays now. */
    val opensApp: Boolean get() = action == Action.Play || action == Action.Search
}

fun parseMusicArgs(args: JsonObject): MusicRequest {
    val action = args.phoneString("action")?.let { wire ->
        MusicRequest.Action.entries.firstOrNull { it.wire == wire }
            ?: throw PhoneToolException("action is play, search, pause, resume, next or previous.")
    } ?: MusicRequest.Action.Play
    val query = args.phoneString("query")?.trim()?.takeIf { it.isNotEmpty() }
    val kind = args.phoneString("kind")?.let { wire ->
        MusicRequest.Kind.entries.firstOrNull { it.wire == wire } ?: throw PhoneToolException("kind is song, artist, album, playlist or genre.")
    }
    val artist = args.phoneString("artist")?.trim()?.takeIf { it.isNotEmpty() }
    val spotify = when (val app = args.phoneString("app") ?: "any") {
        "any" -> false
        "spotify" -> true
        else -> throw PhoneToolException("app is any or spotify, not $app.")
    }
    for ((name, value) in listOf("query" to query, "artist" to artist)) {
        if (value == null) continue
        if (value.length > MAX_MUSIC_TEXT) throw PhoneToolException("$name is at most $MAX_MUSIC_TEXT characters.")
        // It's read out in the question: nothing hidden in it, and on one line.
        if (hidden(value, newlines = false)) throw PhoneToolException("$name has hidden characters or line breaks in it.")
    }
    if ((action == MusicRequest.Action.Play || action == MusicRequest.Action.Search) && query == null) {
        throw PhoneToolException("query is needed to play or search.")
    }
    return MusicRequest(action, query, kind, artist, spotify)
}

/** `phone_camera`: a photo or a short video, after a countdown the user can cancel. */
data class CameraRequest(
    val video: Boolean = false,
    val front: Boolean = false,
    val countdownSeconds: Int = DEFAULT_COUNTDOWN,
    val videoSeconds: Int = DEFAULT_VIDEO_SECONDS,
    /** Uploaded to the gateway too, so the agent can look at it; otherwise only saved to the gallery. */
    val send: Boolean = false,
) {
    companion object {
        const val DEFAULT_COUNTDOWN = 3
        const val MAX_COUNTDOWN = 10
        const val DEFAULT_VIDEO_SECONDS = 10
        const val MAX_VIDEO_SECONDS = 30
    }
}

fun parseCameraArgs(args: JsonObject): CameraRequest {
    val video = when (args.phoneString("mode") ?: "photo") {
        "photo" -> false
        "video" -> true
        else -> throw PhoneToolException("mode is photo or video.")
    }
    val front = when (args.phoneString("camera") ?: "back") {
        "back" -> false
        "front" -> true
        else -> throw PhoneToolException("camera is back or front.")
    }
    val countdown = args.phoneInt("countdown_seconds") ?: CameraRequest.DEFAULT_COUNTDOWN
    // Always some countdown: the user sees what's about to happen and can cancel it.
    if (countdown !in 1..CameraRequest.MAX_COUNTDOWN) throw PhoneToolException("countdown_seconds is 1 to ${CameraRequest.MAX_COUNTDOWN}.")
    val seconds = args.phoneInt("video_seconds") ?: CameraRequest.DEFAULT_VIDEO_SECONDS
    if (seconds !in 1..CameraRequest.MAX_VIDEO_SECONDS) throw PhoneToolException("video_seconds is 1 to ${CameraRequest.MAX_VIDEO_SECONDS}.")
    return CameraRequest(video, front, countdown, seconds, args.phoneBoolean("send") ?: false)
}

/** `phone_record_audio`: start, stop or ask about one recording from the microphone. */
data class RecordRequest(
    val action: Action,
    val maxSeconds: Int = DEFAULT_SECONDS,
    /** Once stopped, uploaded to the gateway so the agent can transcribe it; otherwise only saved on the phone. */
    val send: Boolean = true,
) {
    enum class Action { Start, Stop, Status }

    companion object {
        const val DEFAULT_SECONDS = 300
        const val MAX_SECONDS = 1800
    }
}

fun parseRecordArgs(args: JsonObject): RecordRequest {
    val action = when (args.phoneString("action")) {
        "start" -> RecordRequest.Action.Start
        "stop" -> RecordRequest.Action.Stop
        "status" -> RecordRequest.Action.Status
        else -> throw PhoneToolException("action is start, stop or status.")
    }
    val max = args.phoneInt("max_seconds") ?: RecordRequest.DEFAULT_SECONDS
    if (max !in 1..RecordRequest.MAX_SECONDS) throw PhoneToolException("max_seconds is 1 to ${RecordRequest.MAX_SECONDS}.")
    if (action != RecordRequest.Action.Start && args["max_seconds"].let { it != null && it != JsonNull }) {
        throw PhoneToolException("max_seconds goes with action=start.")
    }
    return RecordRequest(action, max, args.phoneBoolean("send") ?: true)
}

/** `phone_sensors`: which of the phone's sensors to read once. */
enum class PhoneSensor(val wire: String) {
    Accelerometer("accelerometer"), Gyroscope("gyroscope"), Magnetometer("magnetometer"), Light("light"),
    Pressure("pressure"), Proximity("proximity"), Steps("steps"), Orientation("orientation"),
}

/** The sensors asked for; all of them when [args] names none. */
fun parseSensorArgs(args: JsonObject): List<PhoneSensor> {
    val raw = args["sensors"]?.takeIf { it != JsonNull } ?: return PhoneSensor.entries
    val list = raw as? JsonArray ?: throw PhoneToolException("sensors is a list like [\"light\", \"pressure\"].")
    if (list.isEmpty()) return PhoneSensor.entries
    return list.map { item ->
        val wire = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
        PhoneSensor.entries.firstOrNull { it.wire == wire }
            ?: throw PhoneToolException("${wire ?: item} isn't a sensor: use ${PhoneSensor.entries.joinToString { it.wire }}.")
    }.distinct()
}

/** `phone_notify`: a notification of the agent's own, apart from its replies. */
data class NotifyRequest(val title: String, val body: String, val urgency: Urgency, val reply: Boolean) {
    /** low: no sound; normal: as a reply's; high: heads-up, and through Do Not Disturb where the user lets it. */
    enum class Urgency(val wire: String) { Low("low"), Normal("normal"), High("high") }

    companion object {
        const val MAX_TITLE = 80
        const val MAX_BODY = 1000
    }
}

fun parseNotifyArgs(args: JsonObject): NotifyRequest {
    val title = args.phoneString("title")?.trim()?.takeIf { it.isNotEmpty() } ?: throw PhoneToolException("title is needed.")
    val body = args.phoneString("body")?.trim().orEmpty()
    if (title.length > NotifyRequest.MAX_TITLE) throw PhoneToolException("title is at most ${NotifyRequest.MAX_TITLE} characters.")
    if (body.length > NotifyRequest.MAX_BODY) throw PhoneToolException("body is at most ${NotifyRequest.MAX_BODY} characters.")
    // Shown as the app's own: nothing in it may hide or reorder what the user reads.
    if (hidden(title, newlines = false)) throw PhoneToolException("title has hidden characters or line breaks in it.")
    if (hidden(body, newlines = true)) throw PhoneToolException("body has hidden characters in it.")
    val urgency = args.phoneString("urgency")?.let { wire ->
        NotifyRequest.Urgency.entries.firstOrNull { it.wire == wire } ?: throw PhoneToolException("urgency is low, normal or high.")
    } ?: NotifyRequest.Urgency.Normal
    return NotifyRequest(title, body, urgency, args.phoneBoolean("reply") ?: true)
}

/**
 * How many notifications the agent may send: [perChat] an hour from one chat, [total] an hour in all, so a loop in a
 * job can't bury the phone. The gateway's plugin keeps its own limits too.
 */
class PhoneNotifyLimiter(
    private val perChat: Int = 5,
    private val total: Int = 30,
    private val windowMs: Long = 60 * 60_000L,
) {
    private val sent = ArrayDeque<Pair<String, Long>>()

    /** Whether one more from chat [session] may go at [nowMs]; counted when it may. */
    fun allow(session: String, nowMs: Long): Boolean {
        while (sent.isNotEmpty() && nowMs - sent.first().second >= windowMs) sent.removeFirst()
        if (sent.size >= total) return false
        if (sent.count { it.first == session } >= perChat) return false
        sent.addLast(session to nowMs)
        return true
    }
}

private const val MAX_MUSIC_TEXT = 200

private fun JsonObject.phoneString(name: String): String? {
    val value = get(name)
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || !value.isString) throw PhoneToolException("$name must be a string.")
    return value.content
}

private fun JsonObject.phoneInt(name: String): Int? {
    val value = get(name)
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || value.isString) throw PhoneToolException("$name must be a whole number.")
    return value.content.toIntOrNull() ?: throw PhoneToolException("$name must be a whole number.")
}

private fun JsonObject.phoneBoolean(name: String): Boolean? {
    val value = get(name)
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || value.isString) throw PhoneToolException("$name must be true or false.")
    return value.content.toBooleanStrictOrNull() ?: throw PhoneToolException("$name must be true or false.")
}
