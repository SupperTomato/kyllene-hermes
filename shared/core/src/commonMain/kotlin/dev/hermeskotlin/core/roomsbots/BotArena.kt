package dev.hermeskotlin.core.roomsbots

/**
 * Bot Arena: one topic to several bots. [Single] asks each once; [Battle] adds a second round where each bot reads the
 * others' answers, critiques them and revises its own; [Brainstorm] collects independent ideas and has one bot merge
 * them into a final five-point list. After Hermes-Mobil's ArenaEngine (MIT); prompts written anew in English.
 */
enum class ArenaMode { Single, Battle, Brainstorm }

/** One bot's answer in one round; [error] when its turn failed. */
data class ArenaAnswer(val bot: String, val round: Int, val text: String, val error: String? = null) {
    val ok: Boolean get() = error == null && text.isNotBlank()
}

/** The paid turns a run of [mode] over [bots] bots takes: told before it starts. */
fun arenaTurns(mode: ArenaMode, bots: Int): Int = when (mode) {
    ArenaMode.Single -> bots
    ArenaMode.Battle -> bots * 2
    ArenaMode.Brainstorm -> bots + 1
}

/** An arena needs at least two bots and at most [ARENA_MAX_BOTS], and a topic. */
fun arenaReady(topic: String, bots: Int): Boolean = topic.isNotBlank() && bots in 2..ARENA_MAX_BOTS

const val ARENA_MAX_BOTS = 6

/** The prompts each round sends. */
object ArenaPrompts {
    fun first(topic: String): String =
        "Bot Arena. Topic: \"${topic.trim()}\"\n\nAnswer it clearly and concretely, with your reasons."

    fun brainstorm(topic: String): String =
        "Bot Arena brainstorm. Topic: \"${topic.trim()}\"\n\nCome up with creative, original ideas. Any number is fine."

    /** Round two of a battle for [self]: its own answer and the others' ([others], bot to answer). */
    fun battle(topic: String, self: String, others: List<Pair<String, String>>): String =
        "Bot Arena, round 2. Topic: \"${topic.trim()}\"\n\nYour earlier answer:\n$self\n\nThe other bots' answers:\n" +
            others.joinToString("\n\n") { (bot, text) -> "### $bot\n$text" } +
            "\n\nCritique the other answers and name the weak points of yours. Then revise, with your reasons, and end " +
            "with your revised answer."

    /** The synthesis of a brainstorm's [ideas] (bot to ideas). */
    fun synthesis(topic: String, ideas: List<Pair<String, String>>): String =
        "Bot Arena synthesis. Topic: \"${topic.trim()}\"\n\nRead these bots' brainstorm ideas:\n\n" +
            ideas.joinToString("\n\n") { (bot, text) -> "### $bot\n$text" } +
            "\n\nMerge them, drop the repeats, and give a final list of exactly 5 concrete, actionable points."
}

/** The others' good answers of [round] for [bot]'s second round. */
fun arenaOthers(answers: List<ArenaAnswer>, bot: String, round: Int = 1): List<Pair<String, String>> =
    answers.filter { it.round == round && it.bot != bot && it.ok }.map { it.bot to it.text }
