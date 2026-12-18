package dev.hermeskotlin.core.voice.listen4

import dev.hermeskotlin.core.voice.engines.KokoroFile
import dev.hermeskotlin.core.voice.handsfree.HandsFreeModelPack
import dev.hermeskotlin.core.voice.handsfree.HandsFreePackSpec

/**
 * The keyword model listen4 listens with: k2-fsa's GigaSpeech keyword-spotting Zipformer (3.3M parameters, trained
 * with icefall on GigaSpeech XL, Apache-2.0), run by sherpa-onnx. Its encoder and joiner are the int8 ones. The files
 * come from a Hugging Face copy at this commit; each one's SHA-256 is the same as in k2-fsa's own release
 * (`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2`, sherpa-onnx's `kws-models` release), checked
 * file by file. About 6 MB.
 */
object Listen4Packs {
    const val KEYWORDS_REVISION = "e8ca74a794ce66e38a100e7c60c0214189ff4100"
    const val ENCODER = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val DECODER = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx"
    const val JOINER = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
    const val TOKENS = "tokens.txt"

    /** The sentencepiece model typed phrases are spelled with (Listen4KeywordTokens). */
    const val SPELLING = "bpe.model"

    val keywords = HandsFreePackSpec(
        id = "keyword-spotter",
        revision = KEYWORDS_REVISION,
        files = listOf(
            KokoroFile(ENCODER, 4_807_159, "1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678", sha256 = true),
            KokoroFile(DECODER, 1_063_189, "f61ebd3eed3773a44d088d53dfae92dbb6aec4839f4dcaee2d402414741663a3", sha256 = true),
            KokoroFile(JOINER, 163_380, "eae9da0c7e1e6c6a3f4cc42d167899c388f6c6701b94cb96320e4f55df79624c", sha256 = true),
            KokoroFile(TOKENS, 5_006, "fd2ded4050a55d2b1578870ba8697d02371980217806b7558bd0a5cc60f3ba53", sha256 = true),
            KokoroFile(SPELLING, 244_837, "c8a2a0129c4ab8e463164c142f82d25649661b122c8cd0b7aab5c9e80b90ad24", sha256 = true),
        ),
        url = { "https://huggingface.co/mobilebytesensei/sherpa-onnx-kws-zipformer-gigaspeech-3.3M/resolve/$KEYWORDS_REVISION/${it.path}" },
    )
}

/** listen4's model pack, where this build has one (Android's `full` flavour); null on the desktop and in `foss`. */
class Listen4Models(val keywords: HandsFreeModelPack?)
