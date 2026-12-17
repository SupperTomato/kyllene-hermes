package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.settings.SettingsStore
import org.koin.mp.KoinPlatform
import kotlin.math.abs
import kotlin.random.Random

/*
 * A camera in voice mode (round 3, wear3: R3-34-11 and R3-20-10). A photo goes with what's said when the words ask for
 * one ("look at this", "what am I looking at", "read this"), after elec100-design/Hermes-Chat's LiveText trigger; with
 * New scenes on, also each time the scene in front has changed since the last photo sent, after JackoPeru/HermesHub's
 * scene-change sampler, so an unchanged view isn't uploaded again. Neither has a licence: reimplemented from what they
 * do. The frames come from the phone's back camera; a smart-glasses camera (Meta's Wearables SDK) needs an SDK the
 * fork can't take, so the source is an interface a glasses build can fill.
 */

/** Phrases that ask Hermes to look, in the app's languages; matched on words, case and accents aside. */
private val WEAR3_LOOK_PHRASES = listOf(
    // English
    "take a photo", "take a picture", "look at this", "look at that", "what am i looking at", "what is this", "what's this",
    "read this", "read that", "can you see", "what do you see", "check this out",
    // Deutsch
    "mach ein foto", "schau dir das an", "schau mal", "was ist das", "lies das", "lies mal", "was siehst du",
    // Español
    "toma una foto", "haz una foto", "mira esto", "que es esto", "lee esto", "que ves",
    // Français
    "prends une photo", "regarde ca", "regarde ceci", "qu est ce que c est", "lis ceci", "lis ca", "que vois tu",
    // Magyar
    "keszits egy fotot", "nezd meg ezt", "nezd ezt", "mi ez", "olvasd el", "mit latsz",
    // Português
    "tire uma foto", "olha isso", "olhe isso", "o que e isso", "leia isso", "o que voce ve",
    // 中文
    "拍张照", "拍照", "看看这个", "这是什么", "读一下", "你看到了什么",
)

/** [text] in lower case, its accents and punctuation gone, its spaces single: what the phrases are matched against. */
internal fun wear3LookNormal(text: String): String {
    val plain = buildString {
        for (c in text.lowercase()) {
            append(
                when (c) {
                    'á', 'à', 'â', 'ä', 'ã' -> 'a'
                    'é', 'è', 'ê', 'ë' -> 'e'
                    'í', 'ì', 'î', 'ï' -> 'i'
                    'ó', 'ò', 'ô', 'ö', 'õ', 'ő' -> 'o'
                    'ú', 'ù', 'û', 'ü', 'ű' -> 'u'
                    'ç' -> 'c'
                    'ñ' -> 'n'
                    '\'', '’', '-' -> ' '
                    else -> if (c.isLetterOrDigit() || c.isWhitespace()) c else ' '
                },
            )
        }
    }
    return plain.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
}

/** Whether [transcript] asks for a photo. */
fun wear3AsksToLook(transcript: String): Boolean {
    val said = " " + wear3LookNormal(transcript) + " "
    return WEAR3_LOOK_PHRASES.any { phrase ->
        val normal = wear3LookNormal(phrase)
        // Chinese has no spaces: a plain substring. Elsewhere whole words only.
        if (normal.any { it.code > 0x2E80 }) normal in said else " $normal " in said
    }
}

/** A frame: the JPEG to send and a small grey thumbnail ([luma], [SIGNATURE_SIDE] squared, 0..255) to compare scenes. */
class Wear3Frame(val jpeg: ByteArray, val luma: IntArray, val thumbnail: ByteArray? = null) {
    companion object {
        const val SIGNATURE_SIDE = 16
    }
}

/** Where frames come from: the phone's back camera (androidApp), or a glasses camera where a build has one. */
fun interface Wear3FrameSource {
    /** A frame now; null when none can be had (no camera, not allowed, the app out of sight). */
    suspend fun capture(): Wear3Frame?
}

/**
 * Tells a new scene from the last one sent (R3-20-10): two frames differ when enough of their thumbnail's cells moved
 * by more than [cellDelta]; [changedShare] of them is enough. Keeps the last [keep] frames seen, the newest last.
 */
class Wear3SceneSampler(private val cellDelta: Int = 24, private val changedShare: Float = 0.2f, private val keep: Int = 3) {
    private val recent = ArrayDeque<Wear3Frame>()
    private var lastSent: IntArray? = null

    /** The frames kept, oldest first. */
    val frames: List<Wear3Frame> get() = recent.toList()

    fun differs(a: IntArray, b: IntArray): Boolean {
        if (a.size != b.size || a.isEmpty()) return true
        // The whole picture brighter or darker (the exposure settling) isn't a new scene: each is taken against its mean.
        val meanA = a.average()
        val meanB = b.average()
        var changed = 0
        for (i in a.indices) if (abs((a[i] - meanA) - (b[i] - meanB)) > cellDelta) changed++
        return changed >= a.size * changedShare
    }

    /** [frame] was seen; true when it's a scene not sent yet (it's then taken as sent). */
    fun offer(frame: Wear3Frame): Boolean {
        recent.addLast(frame)
        while (recent.size > keep) recent.removeFirst()
        val sent = lastSent
        if (sent != null && !differs(sent, frame.luma)) return false
        lastSent = frame.luma
        return true
    }

    /** [frame] went (the words asked for it): the scene to compare with from now. */
    fun sent(frame: Wear3Frame) {
        lastSent = frame.luma
    }
}

/** Whether a frame goes with what's said, and why. */
internal enum class Wear3VisionReason { Asked, NewScene, None }

/** Whether to take a frame for [transcript]: [whenAsked] and [newScenes] are the two settings. */
internal fun wear3VisionWanted(transcript: String, whenAsked: Boolean, newScenes: Boolean): Boolean =
    whenAsked && (newScenes || wear3AsksToLook(transcript))

/**
 * The camera in voice mode, for the chat's voice photos: a frame for what's said, when the settings and the words want
 * one. The frame source and the settings come from the app's graph; without them (the desktop, tests) nothing is taken.
 */
object Wear3Vision {
    private val sampler = Wear3SceneSampler()

    /** A photo to go with [transcript], or none. */
    suspend fun photoFor(transcript: String): List<OutgoingAttachment> {
        val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() ?: return emptyList()
        val prefs = koin.getOrNull<SettingsStore>()?.settings?.value?.wear3 ?: return emptyList()
        if (!wear3VisionWanted(transcript, prefs.visionWhenAsked, prefs.visionNewScenes)) return emptyList()
        val source = koin.getOrNull<Wear3FrameSource>() ?: return emptyList()
        val frame = runCatching { source.capture() }.getOrNull() ?: return emptyList()
        val reason = when {
            wear3AsksToLook(transcript) -> Wear3VisionReason.Asked.also { sampler.sent(frame) }
            sampler.offer(frame) -> Wear3VisionReason.NewScene
            else -> Wear3VisionReason.None
        }
        if (reason == Wear3VisionReason.None) return emptyList()
        val id = "wear3-" + Random.nextLong().toULong().toString(16)
        return listOf(OutgoingAttachment(id, "camera-$id.jpg", "image/jpeg", frame.jpeg, thumbnail = frame.thumbnail))
    }

}
