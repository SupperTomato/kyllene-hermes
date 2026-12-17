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
import kotlin.concurrent.Volatile

/** A word dictation got wrong ([heard]) and how it was put right before sending ([corrected]), [times] times. */
@Serializable
data class LearnedWord(val heard: String, val corrected: String, val times: Int = 1)

/** Small words a name is never made of: a capital on one of them is the start of a sentence, not a name. */
private val FUNCTION_WORDS = setOf(
    "a", "an", "the", "and", "or", "but", "if", "so", "to", "of", "in", "on", "at", "by", "for", "with", "from", "up",
    "it", "is", "are", "was", "be", "i", "im", "you", "we", "he", "she", "they", "me", "my", "your", "our", "this",
    "that", "these", "those", "what", "when", "where", "who", "how", "why", "can", "do", "does", "did", "not", "no", "yes",
    "please", "thanks", "hi", "hey", "ok", "okay",
)

/**
 * The words swapped between what dictation wrote ([dictated]) and what was sent ([sent]) that look like a name or a
 * term put right, not a rewrite: one to three words for one to three, the new ones with a capital that isn't just a
 * sentence's start ("cube flow" for "Kubeflow", "her mess" for "Hermes", "magpie" for "Magpie"), and alike enough to be
 * the same thing misheard.
 */
fun dictationCorrections(dictated: String, sent: String): List<LearnedWord> {
    val old = dictationWords(dictated)
    val new = dictationWords(sent)
    val found = mutableListOf<LearnedWord>()
    for (hunk in wordDiff(old.map { it.key }, new.map { it.key })) {
        if (hunk.equal) {
            // The same word, written with a capital it didn't have: a name.
            for (offset in 0 until hunk.old.count()) {
                val before = old[hunk.old.first + offset]
                val after = new[hunk.new.first + offset]
                if (before.core == after.core || after.core.none { it.isUpperCase() } || after.key in FUNCTION_WORDS) continue
                val at = hunk.new.first + offset
                val startsSentence = at == 0 || new[at - 1].endsSentence
                val onlyFirstCapital = after.core == before.core.replaceFirstChar { it.uppercase() }
                if (startsSentence && onlyFirstCapital) continue
                found += LearnedWord(before.core, after.core)
            }
            continue
        }
        if (hunk.old.count() !in 1..3 || hunk.new.count() !in 1..3) continue
        val heard = hunk.old.map { old[it] }
        val corrected = hunk.new.map { new[it] }
        val looksLikeName = corrected.any { word ->
            word.core.drop(1).any { it.isUpperCase() } || (word.core.first().isUpperCase() && word.key !in FUNCTION_WORDS)
        }
        if (!looksLikeName) continue
        val heardKey = heard.joinToString("") { it.key }
        val correctedKey = corrected.joinToString("") { it.key }
        if (heardKey.isEmpty() || heardKey == correctedKey || wordSimilarity(heardKey, correctedKey) < MIN_LIKENESS) continue
        found += LearnedWord(heard.joinToString(" ") { it.core }, corrected.joinToString(" ") { it.core })
    }
    return found
}

/**
 * [text] with each [learned] word fixed [minTimes] times or more written as it was fixed (whole words only, any case,
 * the punctuation around them kept), and each of [known] written as it's spelled there wherever it's heard whole.
 */
fun applyDictationVocabulary(text: String, learned: List<LearnedWord>, known: List<String> = emptyList(), minTimes: Int = LEARNED_AFTER): String {
    // The likeliest fix for each misheard phrase, longest phrases first so "her mess" wins over "her".
    val rules = learned.filter { it.times >= minTimes }
        .groupBy { phraseKeys(it.heard) }
        .mapValues { (_, fixes) -> fixes.maxBy { it.times }.corrected }
        .filterKeys { it.isNotEmpty() }
        .entries.sortedByDescending { it.key.size }
    val spellings = known.mapNotNull { term -> term.trim().takeIf { it.isNotEmpty() } }
        .associateBy { phraseKeys(it) }
        .filterKeys { it.isNotEmpty() }
        .entries.sortedByDescending { it.key.size }
    if (rules.isEmpty() && spellings.isEmpty()) return text
    val words = dictationWords(text)
    val out = mutableListOf<DictationWord>()
    var i = 0
    while (i < words.size) {
        val match = (rules.map { it.key to it.value } + spellings.map { it.key to it.value }).firstOrNull { (keys, _) ->
            i + keys.size <= words.size && (keys.indices).all { k ->
                words[i + k].key == keys[k] && (k == 0 || words[i + k].leading.isEmpty()) && (k == keys.lastIndex || words[i + k].trailing.isEmpty())
            }
        }
        if (match == null) {
            out += words[i]
            i++
            continue
        }
        val (keys, written) = match
        out += DictationWord(words[i].leading, written, words[i + keys.size - 1].trailing)
        i += keys.size
    }
    return joinDictationWords(out)
}

private fun phraseKeys(phrase: String): List<String> = dictationWords(phrase).map { it.key }.filter { it.isNotEmpty() }

/** How alike a misheard phrase and its fix must be to be learned. */
private const val MIN_LIKENESS = 0.45

/** Fixed this many times, a misheard word is written the fixed way from then on. */
const val LEARNED_AFTER = 2

/**
 * Dictation's personal vocabulary, kept on the device: the names and terms put right in dictated messages before they
 * were sent ([learn]), fixed in later dictations once fixed [LEARNED_AFTER] times ([apply]). [forget] clears them.
 * Learned and typed-in words are also what the phone's own recognizer is told to expect ([DictationBiasing]).
 */
class DictationVocabulary(private val store: KeyValueStore) {
    private val _learned = MutableStateFlow<List<LearnedWord>>(emptyList())
    val learned: StateFlow<List<LearnedWord>> = _learned.asStateFlow()
    private val lock = Mutex()
    private var loaded = false

    suspend fun load() = lock.withLock { loadLocked() }

    /** What was sent ([sent]) after dictation wrote [dictated]: the names put right are counted. */
    suspend fun learn(dictated: String, sent: String) {
        if (dictated == sent) return
        val fixes = dictationCorrections(dictated, sent)
        if (fixes.isEmpty()) return
        lock.withLock {
            loadLocked()
            var words = _learned.value
            for (fix in fixes) {
                val same = words.indexOfFirst { phraseKeys(it.heard) == phraseKeys(fix.heard) && it.corrected == fix.corrected }
                words = if (same >= 0) {
                    words.toMutableList().also { it[same] = it[same].copy(heard = fix.heard, times = it[same].times + 1) }
                } else {
                    words + fix
                }
            }
            // The most used are kept when there are too many.
            save(words.sortedByDescending { it.times }.take(MAX_WORDS))
        }
    }

    /** [text] with the learned words and the [known] ones written as they should be. */
    fun apply(text: String, known: List<String>): String = applyDictationVocabulary(text, _learned.value, known)

    suspend fun forget() = lock.withLock {
        loaded = true
        save(emptyList())
    }

    /** The words to tell a recognizer to expect: [known] ones first, then the learned ones by use. */
    fun terms(known: List<String>): List<String> =
        (known.map { it.trim() }.filter { it.isNotEmpty() } + _learned.value.sortedByDescending { it.times }.map { it.corrected })
            .distinctBy { it.lowercase() }
            .take(DictationBiasing.MAX_TERMS)

    private suspend fun save(words: List<LearnedWord>) {
        _learned.value = words
        runCatching {
            if (words.isEmpty()) store.remove(KEY) else store.put(KEY, HermesJson.encodeToString(ListSerializer(LearnedWord.serializer()), words))
        }
    }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        _learned.value = runCatching {
            store.get(KEY)?.let { HermesJson.decodeFromString(ListSerializer(LearnedWord.serializer()), it) }
        }.getOrNull().orEmpty()
    }

    companion object {
        const val KEY = "dictation.vocabulary.v1"
        const val MAX_WORDS = 200
    }
}

/**
 * The words the phone's own speech recognizer is told to expect (Android 13's biasing strings): the names typed into
 * Settings and the learned ones. Set as the settings and the vocabulary change; empty, nothing is passed.
 */
object DictationBiasing {
    @Volatile
    var terms: List<String> = emptyList()

    const val MAX_TERMS = 50
}
