package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.time.Clock

/**
 * A dictation tidied by fixed word rules, on the device and with no model: fillers ("um", "uh") go, a spoken
 * self-correction keeps only the correction ("at 2, actually 3" is "at 3", "Tuesday, no, Wednesday" is "Wednesday"), a
 * stuttered word is written once, numbers said as words are written as digits where that reads better ("twenty five",
 * "five percent"), and the spacing, punctuation and capitals where pieces were joined are put right. English words;
 * anything else goes through as it was said.
 */
fun cleanDictation(text: String): String {
    if (text.isBlank()) return text
    var words = dictationWords(text)
    words = withoutFillers(words)
    words = withSelfCorrections(words)
    words = withDigits(words)
    return tidyJoins(joinDictationWords(words))
}

private val FILLERS = setOf("um", "umm", "uh", "uhh", "uhm", "er", "erm", "hmm", "hm", "mm", "mhm")
private val STUTTERS = setOf("i", "a", "an", "the", "to", "and", "of", "in", "on", "it", "is", "we", "you", "that", "this", "for", "with", "my")

private fun withoutFillers(input: List<DictationWord>): List<DictationWord> {
    val words = input.toMutableList()
    var i = 0
    while (i < words.size) {
        val word = words[i]
        // "ER" is an emergency room, not a filler.
        val filler = word.key in FILLERS && word.core.all { it.isLetter() } && !(word.core.length >= 2 && word.core == word.core.uppercase())
        if (filler) {
            // A sentence it closed is closed by the word before it now.
            val closing = word.trailing.filter { it in ".?!" }
            if (closing.isNotEmpty() && i > 0 && !words[i - 1].endsSentence) {
                words[i - 1] = words[i - 1].copy(trailing = words[i - 1].trailing.filterNot { it in ",;" } + closing)
            }
            if (word.leading.isNotEmpty() && i + 1 < words.size) words[i + 1] = words[i + 1].copy(leading = word.leading + words[i + 1].leading)
            words.removeAt(i)
            continue
        }
        if (i + 1 < words.size && word.trailing.isEmpty() && words[i + 1].leading.isEmpty() && word.key in STUTTERS && word.key == words[i + 1].key) {
            words.removeAt(i)
            continue
        }
        i++
    }
    return words
}

private val WEEKDAYS = setOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
private val MONTHS = setOf(
    "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
)

/** Words a correction can only follow after a pause (a comma): "no one came" is no correction. */
private val PAUSED_CUES = setOf(listOf("no"), listOf("sorry"), listOf("wait"))
private val CUES = listOf(listOf("actually"), listOf("no"), listOf("sorry"), listOf("wait"), listOf("i", "mean"), listOf("or", "rather"), listOf("make", "that"))

private enum class Slot { Quantity, Weekday, Month }

private fun slotOf(word: DictationWord): Slot? {
    val key = word.key
    return when {
        key in WEEKDAYS -> Slot.Weekday
        // "May" is a month only with a capital; "may" is a verb.
        key in MONTHS && (key != "may" || word.core.first().isUpperCase()) -> Slot.Month
        key in NUMBER_WORDS || (key.firstOrNull()?.isDigit() == true && key.length <= 6) -> Slot.Quantity
        else -> null
    }
}

/** "at 2, actually 3" is "at 3"; "Tuesday, no, Wednesday" is "Wednesday": a corrected time, number, day or month. */
private fun withSelfCorrections(input: List<DictationWord>): List<DictationWord> {
    val words = input.toMutableList()
    var i = 0
    while (i + 2 < words.size) {
        val kind = slotOf(words[i])
        if (kind == null) {
            i++
            continue
        }
        val cue = CUES.firstOrNull { cue -> i + cue.size + 1 < words.size && words.subList(i + 1, i + 1 + cue.size).map { it.key } == cue }
        if (cue == null) {
            i++
            continue
        }
        var replacement = i + 1 + cue.size
        if (cue in PAUSED_CUES) {
            val paused = words[i].trailing.contains(',') || words[replacement - 1].trailing.contains(',')
            if (!paused || words[replacement].key == "one") {
                i++
                continue
            }
        }
        // "at 2, actually at 3": the repeated word before the number goes too.
        if (i > 0 && replacement + 1 < words.size && words[replacement].key == words[i - 1].key) replacement++
        if (slotOf(words[replacement]) != kind || words[replacement].key == words[i].key) {
            i++
            continue
        }
        words[replacement] = words[replacement].copy(leading = words[i].leading)
        repeat(replacement - i) { words.removeAt(i) }
        i++
    }
    return words
}

private val NUMBER_WORDS: Map<String, Long> = mapOf(
    "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
    "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
    "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40,
    "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
)
private val SCALES: Map<String, Long> = mapOf("hundred" to 100, "thousand" to 1_000, "million" to 1_000_000)

/** What makes a small number read better as a digit: "5 percent", "3 pm", "2 hours". */
private val UNITS = setOf(
    "percent", "pm", "am", "oclock", "minute", "minutes", "hour", "hours", "second", "seconds", "day", "days", "week",
    "weeks", "month", "months", "year", "years", "dollars", "euros", "pounds", "gb", "mb", "kb", "tb", "km", "kg",
    "degrees", "times", "x",
)

/**
 * Number words as digits: a run worth 10 or more ("twenty five" 25, "three hundred" 300), and a smaller one only before
 * a unit ("five percent" 5%, "three pm"). "One of them" and "two people" stay words. "percent" after a number is %.
 */
private fun withDigits(input: List<DictationWord>): List<DictationWord> {
    val out = mutableListOf<DictationWord>()
    var i = 0
    while (i < input.size) {
        val run = numberRun(input, i)
        if (run == null) {
            out += input[i]
            i++
            continue
        }
        val (value, end) = run
        val next = input.getOrNull(end)
        val unit = next?.key in UNITS
        if (value >= 10 || unit) {
            out += DictationWord(input[i].leading, value.toString(), input[end - 1].trailing)
        } else {
            out.addAll(input.subList(i, end))
        }
        i = end
    }
    // "5 percent" is "5%".
    val merged = mutableListOf<DictationWord>()
    for (word in out) {
        val last = merged.lastOrNull()
        if (word.key == "percent" && last != null && last.trailing.isEmpty() && last.core.all { it.isDigit() } && word.leading.isEmpty()) {
            merged[merged.lastIndex] = last.copy(core = last.core + "%", trailing = word.trailing)
        } else {
            merged += word
        }
    }
    return merged
}

private enum class NumberPart { None, Unit, Teen, Tens, Hundred, Big }

/**
 * The number said from [start] on, and where it ends; null where no number starts there. "twenty five", "three
 * hundred and five", "two thousand twenty"; "five six" is two numbers. Lower-case words only ("One" starting a
 * sentence is left as written), and punctuation ends it.
 */
private fun numberRun(words: List<DictationWord>, start: Int): Pair<Long, Int>? {
    var total = 0L
    var current = 0L
    var last = NumberPart.None
    var i = start
    while (i < words.size) {
        val word = words[i]
        if (i > start && word.leading.isNotEmpty()) break
        if (word.core != word.core.lowercase()) break
        val key = word.key
        val small = NUMBER_WORDS[key]
        val scale = SCALES[key]
        val afterScale = last == NumberPart.None || last == NumberPart.Hundred || last == NumberPart.Big
        when {
            small != null && small in 1..9 && (afterScale || last == NumberPart.Tens) -> {
                current += small
                last = NumberPart.Unit
            }
            small != null && small >= 20 && small % 10 == 0L && afterScale -> {
                current += small
                last = NumberPart.Tens
            }
            small != null && (small == 0L || small in 10..19) && afterScale -> {
                // Zero is a number only on its own.
                if (small == 0L && last != NumberPart.None) break
                current += small
                last = NumberPart.Teen
            }
            scale == 100L && (last == NumberPart.Unit || last == NumberPart.Teen) && current % 100 in 1..19 -> {
                current = current - current % 100 + (current % 100) * 100
                last = NumberPart.Hundred
            }
            scale != null && scale >= 1_000 && last != NumberPart.None && last != NumberPart.Big && current > 0 -> {
                total += current * scale
                current = 0
                last = NumberPart.Big
            }
            key == "and" && (last == NumberPart.Hundred || last == NumberPart.Big) && word.trailing.isEmpty() &&
                words.getOrNull(i + 1)?.let { NUMBER_WORDS[it.key] != null && it.leading.isEmpty() && it.core == it.core.lowercase() } == true -> {
                i++
                continue
            }
            else -> break
        }
        i++
        if (word.trailing.isNotEmpty()) break
    }
    if (last == NumberPart.None) return null
    // An "and" the number didn't go on after stays a word.
    if (words[i - 1].key == "and") i--
    return (total + current) to i
}

private val SPACE_BEFORE_MARK = Regex("""\s+([,.;:!?%])""")
private val DOUBLED_COMMA = Regex(""",\s*([,.;:!?])""")
private val MANY_SPACES = Regex("""[ \t]{2,}""")
private val SENTENCE_START = Regex("""(^|[.!?]\s+)(\p{Ll})""")

/** The joins put right: no space before a mark, no comma before another mark, one space apart, capitals after a stop. */
private fun tidyJoins(text: String): String = text
    .replace(SPACE_BEFORE_MARK, "$1")
    .replace(DOUBLED_COMMA, "$1")
    .replace(MANY_SPACES, " ")
    .trim()
    .trimStart(',', ';', ':')
    .trim()
    .replace(SENTENCE_START) { it.groupValues[1] + it.groupValues[2].uppercase() }

/** One dictation as it was heard, before the clean-up or learned words changed it. */
@Serializable
data class HeardDictation(val at: Long, val heard: String, val written: String)

/**
 * The last few dictations the clean-up or learned words changed, as they were heard, so the words said are never lost
 * to a rule: Settings › Voice shows them to copy. Kept on the device only, never in a backup.
 */
class DictationHeardLog(private val store: KeyValueStore, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    private val _entries = MutableStateFlow<List<HeardDictation>>(emptyList())

    /** Newest first. */
    val entries: StateFlow<List<HeardDictation>> = _entries.asStateFlow()
    private val lock = Mutex()
    private var loaded = false

    suspend fun load() = lock.withLock { loadLocked() }

    /** [heard] was written as [written]; nothing is kept where they're the same. */
    suspend fun add(heard: String, written: String) {
        if (heard == written) return
        lock.withLock {
            loadLocked()
            _entries.value = (listOf(HeardDictation(now(), heard, written)) + _entries.value).take(KEEP)
            runCatching { store.put(KEY, HermesJson.encodeToString(ListSerializer(HeardDictation.serializer()), _entries.value)) }
        }
    }

    suspend fun clear() = lock.withLock {
        loaded = true
        _entries.value = emptyList()
        runCatching { store.remove(KEY) }
    }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        _entries.value = runCatching {
            store.get(KEY)?.let { HermesJson.decodeFromString(ListSerializer(HeardDictation.serializer()), it) }
        }.getOrNull().orEmpty()
    }

    companion object {
        const val KEY = "dictation.heard.v1"
        const val KEEP = 10
    }
}
