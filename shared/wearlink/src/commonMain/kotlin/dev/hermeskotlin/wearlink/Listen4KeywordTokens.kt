package dev.hermeskotlin.wearlink

/**
 * How a keyword model spells a typed phrase in its own word pieces (listen4). The keyword spotter (sherpa-onnx's
 * GigaSpeech KWS Zipformer) listens for sequences of the pieces in its `tokens.txt`, which come from a sentencepiece
 * unigram model (`bpe.model` in the same pack). Sentencepiece splits each word into the pieces whose scores add up to
 * the most (Viterbi); this does the same from the model's own scores, so any phrase typed in Settings can be listened
 * for, as long as every letter of it is one the model knows (English letters and the apostrophe for GigaSpeech).
 * Pure Kotlin, so the phone and the watch can share it.
 */
class Listen4KeywordTokens private constructor(private val scores: Map<String, Float>) {
    private val longest = scores.keys.maxOfOrNull { it.length } ?: 0

    /** Every piece the model has, for checking a spelling against `tokens.txt`. */
    val pieces: Set<String> get() = scores.keys

    /**
     * [phrase] as the model's pieces, word by word (each word starting with [WORD_START]); null when a word holds a
     * letter the model can't spell (another script, a digit) or nothing is left to spell.
     */
    fun encode(phrase: String): List<String>? {
        val words = words(phrase) ?: return null
        if (words.isEmpty()) return null
        val out = ArrayList<String>()
        for (word in words) out += spell(WORD_START + word) ?: return null
        return out
    }

    /** The most likely split of [text] into known pieces, or null when none covers it. */
    private fun spell(text: String): List<String>? {
        val n = text.length
        val best = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val from = IntArray(n + 1) { -1 }
        best[0] = 0.0
        for (end in 1..n) {
            for (start in maxOf(0, end - longest) until end) {
                if (best[start] == Double.NEGATIVE_INFINITY) continue
                val score = scores[text.substring(start, end)] ?: continue
                val total = best[start] + score
                if (total > best[end]) {
                    best[end] = total
                    from[end] = start
                }
            }
        }
        if (best[n] == Double.NEGATIVE_INFINITY) return null
        val pieces = ArrayList<String>()
        var end = n
        while (end > 0) {
            val start = from[end]
            pieces += text.substring(start, end)
            end = start
        }
        return pieces.asReversed()
    }

    companion object {
        /** Sentencepiece's mark for the start of a word (U+2581). */
        const val WORD_START = "\u2581"

        /** Pieces and their scores, as a model holds them (tests, and [parse]). */
        fun of(scores: Map<String, Float>): Listen4KeywordTokens = Listen4KeywordTokens(scores.filterKeys { it.isNotEmpty() })

        /**
         * Reads a sentencepiece model file (a ModelProto): its normal pieces and their scores; control, unknown and
         * user-defined pieces (`<blk>`, `<unk>`) are never spelled with. Throws [IllegalArgumentException] on a file
         * that isn't one.
         */
        fun parse(model: ByteArray): Listen4KeywordTokens {
            val scores = HashMap<String, Float>()
            val reader = Proto(model, 0, model.size)
            while (reader.more()) {
                val (field, type) = reader.key()
                if (field == 1 && type == Proto.LENGTH) {
                    val piece = reader.message()
                    var text: String? = null
                    var score = 0f
                    var kind = NORMAL
                    while (piece.more()) {
                        val (f, t) = piece.key()
                        when {
                            f == 1 && t == Proto.LENGTH -> text = piece.bytes().decodeToString()
                            f == 2 && t == Proto.FIXED32 -> score = Float.fromBits(piece.fixed32())
                            f == 3 && t == Proto.VARINT -> kind = piece.varint().toInt()
                            else -> piece.skip(t)
                        }
                    }
                    if (text != null && kind == NORMAL) scores[text] = score
                } else {
                    reader.skip(type)
                }
            }
            require(scores.isNotEmpty()) { "Not a sentencepiece model" }
            return of(scores)
        }

        /** Sentencepiece's ModelProto.SentencePiece.Type.NORMAL. */
        private const val NORMAL = 1

        /** [phrase]'s words in capitals with accents taken off; null when one holds a letter outside A-Z and '. */
        internal fun words(phrase: String): List<String>? {
            val words = ArrayList<String>()
            val word = StringBuilder()
            fun end() {
                val w = word.toString().trim('\'')
                if (w.isNotEmpty()) words += w
                word.clear()
            }
            for (raw in phrase.uppercase()) {
                val c = PLAIN[raw] ?: raw
                when {
                    c in 'A'..'Z' || c == '\'' -> word.append(c)
                    c == '\u2019' -> word.append('\'')
                    c.isWhitespace() || c in SEPARATORS -> end()
                    else -> return null
                }
            }
            end()
            return words
        }

        private const val SEPARATORS = ",.!?;:-\"()"

        private val PLAIN: Map<Char, Char> = buildMap {
            "ÀÁÂÃÄÅĀ".forEach { put(it, 'A') }
            "ÇĆČ".forEach { put(it, 'C') }
            "ÈÉÊËĒĖ".forEach { put(it, 'E') }
            "ÌÍÎÏĪ".forEach { put(it, 'I') }
            "ÑŃ".forEach { put(it, 'N') }
            "ÒÓÔÕÖØŌŐ".forEach { put(it, 'O') }
            "ÙÚÛÜŪŰ".forEach { put(it, 'U') }
            "ÝŸ".forEach { put(it, 'Y') }
            "ŚŠ".forEach { put(it, 'S') }
            "ŹŻŽ".forEach { put(it, 'Z') }
        }
    }
}

/** Just enough of the protobuf wire format to read a sentencepiece model. */
private class Proto(private val data: ByteArray, private var at: Int, private val end: Int) {
    fun more() = at < end

    fun key(): Pair<Int, Int> {
        val key = varint()
        return (key ushr 3).toInt() to (key and 7).toInt()
    }

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            require(at < end && shift < 64) { "Truncated varint" }
            val b = data[at++].toInt() and 0xff
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b < 0x80) return result
            shift += 7
        }
    }

    fun fixed32(): Int {
        require(at + 4 <= end) { "Truncated fixed32" }
        val v = (data[at].toInt() and 0xff) or ((data[at + 1].toInt() and 0xff) shl 8) or
            ((data[at + 2].toInt() and 0xff) shl 16) or ((data[at + 3].toInt() and 0xff) shl 24)
        at += 4
        return v
    }

    fun bytes(): ByteArray {
        val size = varint()
        require(size >= 0 && at + size <= end) { "Truncated field" }
        val out = data.copyOfRange(at, at + size.toInt())
        at += size.toInt()
        return out
    }

    fun message(): Proto {
        val size = varint()
        require(size >= 0 && at + size <= end) { "Truncated message" }
        val inner = Proto(data, at, at + size.toInt())
        at += size.toInt()
        return inner
    }

    fun skip(type: Int) {
        when (type) {
            VARINT -> varint()
            FIXED64 -> at += 8
            LENGTH -> {
                // Read the length first: `at += varint()` would add it to where the length started.
                val size = varint()
                require(size >= 0 && at + size <= end) { "Truncated field" }
                at += size.toInt()
            }
            FIXED32 -> at += 4
            else -> throw IllegalArgumentException("Unknown wire type $type")
        }
        require(at <= end) { "Truncated field" }
    }

    companion object {
        const val VARINT = 0
        const val FIXED64 = 1
        const val LENGTH = 2
        const val FIXED32 = 5
    }
}
