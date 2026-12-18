package dev.hermeskotlin.core.voice.handsfree

/*
 * Whom a line said in a hands-free call is for (R4-1-4). The rules are Radio's AddressingRules and AsideGuard's claim
 * (beejsbj/radio @03b79c3, Apache-2.0: app/call/.../AddressingRules.kt, AsideGuard.kt), ported to one assistant that
 * answers to a few names ("Hermes", "Luna", the profile's) instead of several bots. Plain string rules, no model: they
 * cost nothing and never leave the phone.
 */
object Handsfree4Addressing {
    /**
     * Whether [transcript] calls one of [names] the way you call to someone: it opens a sentence (after at most a
     * greeting or a filler) followed by a comma, the end, or an ask ("Hermes, what's on today", "okay Hermes remind
     * me"); it closes a sentence after a comma ("what's on today, Hermes"); it's set off by commas before an ask; or
     * it follows "hey"/"hi" opening the line. A name only mentioned ("tell Hermes's owner", "Hermes said it's late"),
     * inside quotes, or after a relation word ("my friend, Hermes,") is not.
     */
    fun addressed(transcript: String, names: List<String>): Boolean {
        val parts = nameWords(names)
        if (parts.isEmpty()) return false
        return sentences(unquoted(transcript)).any { calls(it, parts) }
    }

    /**
     * Whether [transcript] is only a claim of a held line: one of [names] alone ("Hermes."), first with a fixed tail
     * ("Hermes, that was for you", "Hermes, go ahead"), or with an explicit "for" ("that was for Hermes"), give or take
     * an opener ("oh", "um") or a "please". Never the name with other words: that's a request of its own.
     */
    fun bareName(transcript: String, names: List<String>): Boolean {
        var words = transcript.lowercase().split(Regex("\\s+")).map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        words = words.dropWhile { it in OPENERS }.dropLastWhile { it in CLOSERS }
        if (words.isEmpty()) return false
        for (name in nameWords(names)) {
            val bare = name.map { w -> w.filter { it.isLetterOrDigit() } }
            if (words == bare) return true
            if (TAILS.any { words == bare + it }) return true
            if (FOR_FORMS.any { words == it + "for" + bare }) return true
        }
        return false
    }

    private data class Word(val word: String, val possessive: Boolean, val pauseAfter: Boolean)

    private fun nameWords(names: List<String>): List<List<String>> =
        names.map { it.lowercase().replace('-', ' ').replace('_', ' ').split(Regex("\\s+")).filter(String::isNotEmpty) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.size }

    /** [transcript] without what it quotes: a quote left open runs to the end of the line. */
    private fun unquoted(transcript: String): String = transcript.replace(Regex("\"[^\"]*(\"|$)|“[^”]*(”|$)"), " ")

    private fun sentences(transcript: String): List<List<Word>> =
        transcript.split(Regex("[.?!;]+")).map { sentence ->
            Regex("[\\p{L}\\p{N}'’]+|[,:—–-]").findAll(sentence).map { it.value }.toList().let { tokens ->
                tokens.mapIndexedNotNull { i, token ->
                    if (!token[0].isLetterOrDigit()) return@mapIndexedNotNull null
                    val lower = token.lowercase().replace('’', '\'')
                    val possessive = lower.endsWith("'s") || lower.endsWith("s'")
                    val bare = lower.removeSuffix("'s").removeSuffix("'")
                    Word(bare, possessive, pauseAfter = tokens.getOrNull(i + 1)?.let { !it[0].isLetterOrDigit() } == true)
                }
            }
        }.filter { it.isNotEmpty() }

    private fun calls(sentence: List<Word>, names: List<List<String>>): Boolean {
        val words = sentence.map { it.word }
        var start = 0
        while (start < sentence.size && sentence[start].word in FILLERS) start++
        for (name in names) {
            for (at in words.indices) {
                if (!startsWith(words, at, name)) continue
                val last = sentence[at + name.size - 1]
                if (last.possessive) continue
                val before = sentence.getOrNull(at - 1)
                val next = sentence.getOrNull(at + name.size)
                val asks = next != null && (next.word in ASK_OPENERS || asksQuestion(sentence, at + name.size))
                val called = when {
                    // "hey Hermes" opening the line, whatever follows; "Hey, Hermes said…" (a pause) is the subject.
                    before != null && before.word in GREETINGS && !before.pauseAfter && at - 1 < start -> true
                    isAboutSomeone(sentence, at, name.size) -> false
                    // "Hermes said it'd rain": the name is the subject, unless a question follows ("Hermes is it…").
                    next != null && !last.pauseAfter && next.word in ABOUT_WORDS && !asksQuestion(sentence, at + name.size) -> false
                    at == start -> next == null || last.pauseAfter || asks
                    before != null && before.pauseAfter && last.pauseAfter -> asks
                    before != null && before.pauseAfter && next == null -> true
                    else -> false
                }
                if (called) return true
            }
        }
        return false
    }

    private fun isAboutSomeone(sentence: List<Word>, at: Int, size: Int): Boolean {
        if (sentence.getOrNull(at - 1)?.word.let { it == "called" || it == "named" }) return true
        for (i in maxOf(1, at - 4) until at) {
            if (sentence[i].word in RELATIONS && !sentence[i].possessive && sentence[i - 1].word in DETERMINERS) return true
        }
        val after = at + size
        if (!sentence[after - 1].pauseAfter || sentence.getOrNull(after)?.word !in DETERMINERS) return false
        val appositive = sentence.drop(after).take(4)
        val closes = appositive.indexOfFirst { it.pauseAfter }
        return closes >= 0 && appositive.take(closes + 1).any { it.word in RELATIONS && !it.possessive }
    }

    private fun asksQuestion(sentence: List<Word>, at: Int): Boolean {
        if (sentence.getOrNull(at)?.word !in QUESTION_AUXILIARIES) return false
        val subject = sentence.getOrNull(at + 1)?.word
        if (subject != "there") return subject in QUESTION_SUBJECTS
        val existential = sentence.getOrNull(at + 2)?.word
        return existential in EXISTENTIALS && !(existential == "a" && sentence.getOrNull(at + 3)?.word in AMOUNTS)
    }

    private fun startsWith(words: List<String>, at: Int, name: List<String>): Boolean =
        at >= 0 && at + name.size <= words.size && name.indices.all { words[at + it] == name[it] }

    private val GREETINGS = setOf("hey", "hi", "hello", "yo", "oi")
    private val FILLERS = GREETINGS + setOf("then", "okay", "ok", "oh", "so", "um", "uh", "er", "erm", "and", "right", "well", "alright", "actually", "now", "thanks", "thank", "you")
    private val ABOUT_WORDS = setOf(
        "said", "says", "say", "told", "tells", "is", "was", "isn't", "wasn't", "has", "had", "hasn't",
        "will", "won't", "wants", "wanted", "needs", "needed", "thinks", "thought", "called", "calls",
        "texted", "texts", "asked", "asks", "mentioned", "and", "or", "got", "went", "came", "likes",
        "loves", "hates", "knows", "knew", "sent", "left", "just", "always", "never", "isnt", "wasnt",
    )
    private val DETERMINERS = setOf("my", "our", "your", "his", "her", "their", "a", "an", "the", "this", "that", "one")
    private val QUESTION_AUXILIARIES = setOf("is", "will")
    private val QUESTION_SUBJECTS = setOf("it", "this", "we", "you", "i", "he", "she", "they", "anyone", "anybody", "everyone")
    private val EXISTENTIALS = setOf("any", "anything", "anyone", "anybody", "enough", "some", "something", "a", "an", "another", "much", "many")
    private val AMOUNTS = setOf("lot", "bit", "couple", "few", "little")
    private val RELATIONS = setOf(
        "sister", "brother", "mum", "mom", "mother", "dad", "father", "son", "daughter", "wife",
        "husband", "partner", "friend", "boss", "colleague", "cousin", "aunt", "uncle", "niece",
        "nephew", "grandma", "grandpa", "neighbour", "neighbor", "teacher", "doctor", "girlfriend",
        "boyfriend", "roommate", "flatmate", "coworker", "manager", "named", "called",
    )
    private val ASK_OPENERS = setOf(
        "what", "what's", "whats", "when", "where", "who", "why", "how", "which",
        "can", "could", "would", "do", "did", "have", "are", "please", "quick", "listen",
        "i", "i'm", "im", "i've", "i'd", "we", "we're", "let's", "lets", "let",
        "tell", "remind", "set", "add", "find", "check", "play", "read", "show", "give", "make", "put",
        "help", "start", "stop", "book", "order", "send", "note", "write", "look", "pull", "open", "any", "you",
        "scrap", "cancel", "forget", "ignore", "never", "take", "bring", "call", "get", "pass", "turn", "go", "ask",
        "run", "schedule", "update", "delete", "remove", "move", "change", "search", "pick", "keep", "text", "save",
    )

    /** Words that may come before a bare name or the claim: never "yes" or "okay", which may answer a question. */
    private val OPENERS = setOf("oh", "um", "uh", "hey", "so", "sorry", "well")
    private val CLOSERS = setOf("please", "thanks", "sorry")
    private val TAILS = listOf(
        listOf("that", "was", "for", "you"), listOf("thats", "for", "you"), listOf("that", "is", "for", "you"),
        listOf("go", "ahead"),
    )
    private val FOR_FORMS = listOf(
        emptyList(), listOf("thats"), listOf("that", "was"), listOf("that", "is"), listOf("this", "is"),
        listOf("it", "was"), listOf("its"), listOf("that", "one", "was"),
    )
}

/** What the quick check said a line was: for Hermes, or for someone in the room. */
enum class Handsfree4Verdict { ForHermes, Room }

/** Why a line was held back. */
enum class Handsfree4HeldWhy {
    /** The quick check heard it as said to someone in the room. */
    Room,

    /** Nothing was said to Hermes for a while, and the line didn't call it by name. */
    Quiet,
}

/** What becomes of a finished line in a hands-free call. */
sealed interface Handsfree4Admission {
    /** It goes to Hermes as [text]: the line itself, or a held line its name just claimed ([claimed]). */
    data class Send(val text: String, val claimed: Boolean = false) : Handsfree4Admission

    /** Kept on the phone: no turn, nothing in the chat. */
    data class Held(val why: Handsfree4HeldWhy) : Handsfree4Admission
}

/**
 * The room-aside gate of one hands-free call (Radio's OwnVoiceGate's addressing half and AsideGuard). Open when the
 * call starts, since starting it is talking to Hermes; while open every line goes. It closes after [quietMs] with
 * nothing sent and no reply, or when the quick check hears a line as said to the room; while closed only a line
 * that calls Hermes by name, or one the check says was for Hermes, goes and opens it again. The latest held line can be
 * claimed by the name alone within [claimMs]. Times are a monotonic clock's, in ms.
 */
class Handsfree4AsideGate(private val quietMs: Long, private val claimMs: Long = HANDSFREE4_CLAIM_MS) {
    var open = true
        private set
    private var lastActivity = 0L
    private var held: String? = null
    private var heldAt = 0L

    /** The call started at [now]: open, nothing held. */
    fun started(now: Long) {
        open = true
        lastActivity = now
        held = null
    }

    /** Something to Hermes or from it happened at [now] (a turn, a reply ending): the quiet counts from here. */
    fun activity(now: Long) {
        if (now > lastActivity) lastActivity = now
    }

    /** Whether a held line waits for its claim at [now]. */
    fun holding(now: Long): Boolean = held != null && now - heldAt <= claimMs

    /**
     * What becomes of [line], said by the owner at [now], given [names] Hermes answers to and the quick check's
     * [verdict] (null: off, failed or too slow, so the phone's rules decide).
     */
    fun decide(line: String, names: List<String>, verdict: Handsfree4Verdict?, now: Long): Handsfree4Admission {
        if (open && now - lastActivity >= quietMs) open = false
        val waiting = held?.takeIf { now - heldAt <= claimMs }
        held = null
        if (Handsfree4Addressing.bareName(line, names)) return admit(now, waiting ?: line, claimed = waiting != null)
        if (Handsfree4Addressing.addressed(line, names)) return admit(now, line)
        return when (verdict) {
            Handsfree4Verdict.ForHermes -> admit(now, line)
            Handsfree4Verdict.Room -> hold(line, now, Handsfree4HeldWhy.Room)
            null -> if (open) admit(now, line) else hold(line, now, Handsfree4HeldWhy.Quiet)
        }
    }

    private fun admit(now: Long, text: String, claimed: Boolean = false): Handsfree4Admission {
        open = true
        activity(now)
        return Handsfree4Admission.Send(text, claimed)
    }

    private fun hold(line: String, now: Long, why: Handsfree4HeldWhy): Handsfree4Admission {
        open = false
        held = line
        heldAt = now
        return Handsfree4Admission.Held(why)
    }
}

/** How long a held line waits for Hermes's name, from when it was held. */
const val HANDSFREE4_CLAIM_MS = 10_000L

/** The names Hermes answers to in a call: its own, the app's, and the profile's when it has one of its own. */
fun handsfree4Names(profile: String?): List<String> =
    listOfNotNull("Hermes", "Luna", profile?.trim()?.takeIf { it.isNotEmpty() && !it.equals("default", ignoreCase = true) })
