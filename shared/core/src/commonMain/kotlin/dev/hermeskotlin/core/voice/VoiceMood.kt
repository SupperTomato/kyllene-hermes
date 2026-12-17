package dev.hermeskotlin.core.voice

/** The expression a reply gives the voice's orb ([replyMood]). */
enum class VoiceMood { Neutral, Happy, Sad, Surprised, Angry, Embarrassed }

/**
 * The hint that lets the model tag its replies with a mood, added to the instruction a new chat starts with while
 * Settings › Voice › Mood tags is on. The tags are never shown nor said.
 */
const val VOICE_MOOD_HINT = "You may start a reply with one mood tag for the voice's expression: [MOOD:happy], [MOOD:sad], " +
    "[MOOD:surprised], [MOOD:angry], [MOOD:embarrassed] or [MOOD:neutral]. The app hides the tag; use at most one per reply."

/**
 * The mood of [reply]: its last `[MOOD:…]` tag, or, with none, what its words lean to (a few telling words and an
 * exclamation, scored), Neutral when nothing stands out. Null for a reply with no words yet.
 */
fun replyMood(reply: String): VoiceMood? {
    if (reply.isBlank()) return null
    MOOD_TAG.findAll(reply).lastOrNull()?.let { tag ->
        return VoiceMood.entries.firstOrNull { it.name.equals(tag.groupValues[1], ignoreCase = true) } ?: VoiceMood.Neutral
    }
    val words = WORD.findAll(reply.lowercase()).map { it.value }.toList()
    val scores = MOOD_WORDS.mapValues { (_, cues) -> words.count { it in cues } }.toMutableMap()
    if ('!' in reply) scores[VoiceMood.Happy] = (scores[VoiceMood.Happy] ?: 0) + 1
    val best = scores.maxByOrNull { it.value } ?: return VoiceMood.Neutral
    // One telling word needs company: an exclamation alone, or one "sorry", leaves it neutral.
    return if (best.value >= 2) best.key else VoiceMood.Neutral
}

/** [text] without its mood tags, for showing it. */
fun withoutMoodTags(text: String): String = if ('[' !in text) text else text.replace(MOOD_TAG_SPACED, "")

private val MOOD_TAG = Regex("""\[\s*mood\s*:\s*([A-Za-z]+)\s*]""", RegexOption.IGNORE_CASE)
private val MOOD_TAG_SPACED = Regex("""[ \t]*\[\s*mood\s*:\s*[A-Za-z_-]{1,24}\s*][ \t]?""", RegexOption.IGNORE_CASE)
private val WORD = Regex("""[a-z']+""")

private val MOOD_WORDS = mapOf(
    VoiceMood.Happy to setOf("great", "glad", "happy", "awesome", "excellent", "wonderful", "congratulations", "nice", "yay", "love", "perfect"),
    VoiceMood.Sad to setOf("sorry", "unfortunately", "sad", "afraid", "failed", "couldn't", "can't", "lost", "regret", "miss"),
    VoiceMood.Surprised to setOf("wow", "whoa", "surprising", "unexpected", "surprised", "interesting", "amazing"),
    VoiceMood.Angry to setOf("angry", "furious", "unacceptable", "annoying", "frustrating", "ridiculous"),
    VoiceMood.Embarrassed to setOf("oops", "embarrassing", "embarrassed", "apologies", "mistake", "whoops", "blush"),
)
