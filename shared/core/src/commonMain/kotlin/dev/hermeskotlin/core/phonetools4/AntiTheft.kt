package dev.hermeskotlin.core.phonetools4

import dev.hermeskotlin.core.auth.secureRandomBytes
import dev.hermeskotlin.core.auth.sha256
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneAccessKept
import dev.hermeskotlin.core.storage.KeyValueStore
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * The anti-theft tools' settings (round 4, phonetools4 [R4-1-27]), in `AppSettings.phoneTools4`, this device's only.
 * Everything is off: each tool is also off on its own switch under Phone tools, and none acts until the user has
 * armed anti-theft here, which needs a theft code (kept apart, hashed, in [AntiTheftStore]).
 */
@Serializable
data class PhoneTools4Settings(
    /** The anti-theft tools may act. Off by default; turning it on needs a theft code. */
    val theftArmed: Boolean = false,
    /** A notification and a note in the trail when the phone's SIM changes. Off by default. */
    val theftSimWatch: Boolean = false,
    /** How long an ambient-audio clip is: 15, 30 or 60 seconds. */
    val theftAudioSeconds: Int = 30,
    /** How often the trail of places adds one while it runs: 15, 30 or 60 minutes. */
    val theftTrailMinutes: Int = 30,
) {
    companion object {
        val AUDIO_CHOICES = listOf(15, 30, 60)
        val TRAIL_CHOICES = listOf(15, 30, 60)
    }
}

/** The anti-theft phone tools, in the order Settings lists them. */
val THEFT_TOOLS: List<PhoneTool> = listOf(
    PhoneTool.TheftPhotos, PhoneTool.TheftLocation, PhoneTool.TheftAudio, PhoneTool.TheftLock, PhoneTool.TheftResponse,
)

/** One place in the trail: kept on the phone, handed to the agent only when it asks with the code. */
@Serializable
data class TrailPoint(val atMillis: Long, val lat: Double, val lon: Double, val accuracyM: Float? = null)

/** Something anti-theft kept on the phone: a photo or a clip (files stay on the phone), or a SIM change. */
@Serializable
data class TheftEvent(val atMillis: Long, val kind: Kind, val detail: String = "") {
    enum class Kind { Photo, Audio, SimChanged, Locked, WrongCode }
}

/** What anti-theft keeps, encrypted on the phone. The code is kept only as a salted hash. */
@Serializable
data class AntiTheftState(
    val codeSalt: String = "",
    val codeHash: String = "",
    /** When each wrong code came, the last hour's. */
    val wrongAt: List<Long> = emptyList(),
    /** The trail runs until then (0: not running). */
    val trailUntil: Long = 0,
    val trail: List<TrailPoint> = emptyList(),
    val events: List<TheftEvent> = emptyList(),
    /** A hash of the SIMs in the phone when last looked; empty until the SIM watch first looks. */
    val simPrint: String = "",
) {
    val hasCode: Boolean get() = codeHash.isNotEmpty()
}

class AntiTheftStore(store: KeyValueStore, scope: CoroutineScope, private val now: () -> Long = ::getTimeMillis) :
    PhoneAccessKept<AntiTheftState>(store, scope, "phonetools4.theft.v1", AntiTheftState.serializer(), AntiTheftState()) {

    suspend fun state(): AntiTheftState {
        loaded.first { it }
        return value.value
    }

    /** Sets the theft code (at least [MIN_CODE] characters, spaces at the ends dropped). False when it's too short. */
    fun setCode(code: String): Boolean {
        val c = code.trim()
        if (c.length < MIN_CODE) return false
        val salt = hex(secureRandomBytes(16))
        update { it.copy(codeSalt = salt, codeHash = hash(salt, c), wrongAt = emptyList()) }
        return true
    }

    /**
     * Checks the [code] the agent gave. Null when it's right; otherwise why not, in words for the agent. After
     * [MAX_WRONG] wrong codes in an hour, every code is refused until that hour has passed, the right one too.
     */
    suspend fun checkCode(code: String?): String? {
        val s = state()
        if (!s.hasCode) return NOT_ARMED
        val t = now()
        val recent = s.wrongAt.filter { it > t - HOUR_MS }
        if (recent.size >= MAX_WRONG) return LOCKED_OUT
        val given = code?.trim().orEmpty()
        if (given.isNotEmpty() && constantTimeEquals(hash(s.codeSalt, given), s.codeHash)) return null
        update { it.copy(wrongAt = (recent + t).takeLast(MAX_WRONG), events = keep(it.events + TheftEvent(t, TheftEvent.Kind.WrongCode))) }
        return if (given.isEmpty()) NO_CODE else WRONG_CODE
    }

    fun note(kind: TheftEvent.Kind, detail: String = "") {
        val t = now()
        update { it.copy(events = keep(it.events + TheftEvent(t, kind, detail.take(120)))) }
    }

    fun startTrail(hours: Int) {
        val t = now()
        update { it.copy(trailUntil = t + hours.coerceIn(1, MAX_TRAIL_HOURS) * HOUR_MS) }
    }

    fun stopTrail() {
        update { it.copy(trailUntil = 0) }
    }

    /** Whether the trail runs now (it stops by itself when its time is up). */
    fun trailRunning(): Boolean = value.value.trailUntil > now()

    fun addPoint(point: TrailPoint) {
        update { s -> s.copy(trail = (s.trail + point).filter { it.atMillis > now() - TRAIL_KEEP_MS }.takeLast(MAX_POINTS)) }
    }

    /** The SIM print changed from a known one: true once per change (the first look only remembers it). */
    fun simSeen(print: String): Boolean {
        var changed = false
        update { s ->
            changed = s.simPrint.isNotEmpty() && s.simPrint != print
            s.copy(simPrint = print, events = if (changed) keep(s.events + TheftEvent(now(), TheftEvent.Kind.SimChanged)) else s.events)
        }
        return changed
    }

    /** Forgets the trail and every event (the files are deleted by the platform). The code stays. */
    fun clearKept() {
        update { it.copy(trail = emptyList(), events = emptyList(), trailUntil = 0) }
    }

    /** Disarming forgets the code too. */
    fun forgetCode() {
        update { it.copy(codeSalt = "", codeHash = "", wrongAt = emptyList(), trailUntil = 0) }
    }

    private fun keep(events: List<TheftEvent>) = events.filter { it.atMillis > now() - EVENT_KEEP_MS }.takeLast(MAX_EVENTS)

    companion object {
        const val MIN_CODE = 6
        const val MAX_WRONG = 5
        const val HOUR_MS = 60L * 60 * 1000
        const val MAX_TRAIL_HOURS = 48
        const val MAX_POINTS = 200
        const val MAX_EVENTS = 200
        const val TRAIL_KEEP_MS = 7 * 24 * HOUR_MS
        const val EVENT_KEEP_MS = 30 * 24 * HOUR_MS
        const val NOT_ARMED = "Anti-theft is not armed on the phone: the user can arm it in Settings › Phone › Anti-theft."
        const val NO_CODE = "Give the theft code the user set on the phone (code)."
        const val WRONG_CODE = "That isn't the theft code set on the phone."
        const val LOCKED_OUT = "Too many wrong theft codes in the last hour: the phone refuses every code until the hour has passed."

        fun hash(salt: String, code: String): String = hex(sha256((salt + ":" + code).encodeToByteArray()))

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

        private fun constantTimeEquals(a: String, b: String): Boolean {
            if (a.length != b.length) return false
            var diff = 0
            for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
            return diff == 0
        }
    }
}

/**
 * Whether an anti-theft [tool] may act now: armed in Settings, and the agent gave the right theft code. Null when it
 * may; otherwise why not, which the bridge records as a setting's refusal. Every call that passes is still the
 * tool's own switch and (unless the user turned it off) its question on the phone.
 */
suspend fun antiTheftRefusal(settings: PhoneTools4Settings?, store: AntiTheftStore, args: JsonObject): String? {
    if (settings?.theftArmed != true) return AntiTheftStore.NOT_ARMED
    return store.checkCode((args["code"] as? JsonPrimitive)?.takeIf { it.isString }?.content)
}

/** The trail of places's actions (`phone_theft_location`). */
enum class TheftLocationAction { Now, TrailStart, TrailStop, Trail }

fun parseTheftLocationAction(args: JsonObject): TheftLocationAction =
    when ((args["action"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.lowercase() ?: "now") {
        "now" -> TheftLocationAction.Now
        "trail_start" -> TheftLocationAction.TrailStart
        "trail_stop" -> TheftLocationAction.TrailStop
        "trail" -> TheftLocationAction.Trail
        else -> throw PhoneToolException("action is now, trail_start, trail_stop or trail.")
    }

/** How many hours a trail runs: `hours`, 1 to 48, default 24. */
fun theftTrailHours(args: JsonObject): Int =
    ((args["hours"] as? JsonPrimitive)?.intOrNull ?: 24).coerceIn(1, AntiTheftStore.MAX_TRAIL_HOURS)

/** Which cameras a theft photo uses: `camera` front, back or both (default both). */
fun theftCameras(args: JsonObject): List<Boolean> =
    when ((args["camera"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.lowercase() ?: "both") {
        "front" -> listOf(true)
        "back" -> listOf(false)
        "both" -> listOf(true, false)
        else -> throw PhoneToolException("camera is front, back or both.")
    }

/** How long an ambient clip is: `seconds` when given (5 to 90, inside the gateway's wait), else the user's choice. */
fun theftAudioSeconds(args: JsonObject, settings: PhoneTools4Settings): Int =
    ((args["seconds"] as? JsonPrimitive)?.intOrNull ?: settings.theftAudioSeconds).coerceIn(5, 90)

/** A hash of the SIMs' identity as the phone sees them (carrier ids, countries, slots), never the numbers themselves. */
fun simPrint(cards: List<String>): String = if (cards.isEmpty()) "none" else AntiTheftStore.hash("sim", cards.sorted().joinToString("|"))
