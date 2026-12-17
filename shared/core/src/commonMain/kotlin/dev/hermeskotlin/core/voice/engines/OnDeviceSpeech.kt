package dev.hermeskotlin.core.voice.engines

import kotlinx.coroutines.flow.StateFlow

/** One file of a speech model, pinned by its size and SHA-256. */
data class SpeechModelFile(val name: String, val bytes: Long, val sha256: String)

/** How sherpa-onnx runs a model. */
enum class SpeechModelKind {
    /** OpenAI Whisper: an encoder and a decoder; many languages, at most 30 s at a time. */
    Whisper,

    /** NVIDIA NeMo transducer (Parakeet TDT): encoder, decoder and joiner. */
    NemoTransducer,
}

/**
 * A speech-to-text model this phone can download and run, pinned to one Hugging Face [revision] so the files and their
 * hashes never change under it. [english] models take no language.
 */
data class SpeechModelSpec(
    val id: String,
    val label: String,
    val kind: SpeechModelKind,
    val english: Boolean,
    val licence: String,
    val repository: String,
    val revision: String,
    val files: List<SpeechModelFile>,
    val host: String = "https://huggingface.co",
) {
    val totalBytes: Long get() = files.sumOf { it.bytes }

    fun url(file: SpeechModelFile): String = "$host/$repository/resolve/$revision/${file.name}"

    /** The file playing [role] (`encoder`, `decoder`, `joiner`, `tokens`). */
    fun file(role: String): SpeechModelFile = files.first { role in it.name }
}

/** The models Settings › Voice offers, smallest first. */
object SpeechModelCatalogue {
    /** Whisper tiny, multilingual, int8 (sherpa-onnx's export): about 104 MB, quick, rough on hard words. */
    val whisperTiny = SpeechModelSpec(
        id = "whisper-tiny-int8",
        label = "Whisper tiny",
        kind = SpeechModelKind.Whisper,
        english = false,
        licence = "OpenAI Whisper, MIT",
        repository = "csukuangfj/sherpa-onnx-whisper-tiny",
        revision = "65176e2deb88badc814a94058666cadccc29b61c",
        files = listOf(
            SpeechModelFile("tiny-encoder.int8.onnx", 12_937_772, "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434"),
            SpeechModelFile("tiny-decoder.int8.onnx", 89_855_401, "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925"),
            SpeechModelFile("tiny-tokens.txt", 816_730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"),
        ),
    )

    /** NVIDIA Parakeet TDT 0.6B v2, English, int8 (sherpa-onnx's export): about 660 MB, close to a server's accuracy. */
    val parakeet = SpeechModelSpec(
        id = "parakeet-tdt-0.6b-v2-int8",
        label = "Parakeet TDT 0.6B v2",
        kind = SpeechModelKind.NemoTransducer,
        english = true,
        licence = "NVIDIA Parakeet TDT 0.6B v2, CC-BY-4.0",
        repository = "csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8",
        revision = "84b478d541cdbf0c296a7ab5f1e20a6f8f998114",
        files = listOf(
            SpeechModelFile("encoder.int8.onnx", 652_282_309, "92a10bd9c23936ea0566c29f963bc57c2a5df4261b6a8921c39abea66557ca8b"),
            SpeechModelFile("decoder.int8.onnx", 7_257_753, "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41"),
            SpeechModelFile("joiner.int8.onnx", 1_739_080, "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428"),
            SpeechModelFile("tokens.txt", 9_384, "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d"),
        ),
    )

    val all: List<SpeechModelSpec> = listOf(whisperTiny, parakeet)

    fun byId(id: String): SpeechModelSpec? = all.firstOrNull { it.id == id }
}

/** Where a model stands on this phone. */
sealed interface SpeechModelState {
    data object NotInstalled : SpeechModelState

    /** [received] of [total] bytes are here (a download carried on from where an earlier one stopped counts them). */
    data class Downloading(val received: Long, val total: Long) : SpeechModelState

    data object Installed : SpeechModelState

    /** The last download failed: [problem] says why, [detail] adds what the system said. */
    data class Failed(val problem: SpeechModelProblem, val detail: String? = null) : SpeechModelState
}

/** Why a model couldn't be downloaded or run. */
enum class SpeechModelProblem { NoSpace, Network, Checksum, Unsupported, Other }

/** Why this device can't run speech models at all. */
enum class OnDeviceSpeechUnsupported {
    /** The engine is built for 64-bit ARM phones only. */
    NotArm64,

    /** The engine's native library didn't load. */
    EngineMissing,
}

/**
 * Speech models downloaded to this phone and run on it (sherpa-onnx), for speech-to-text that needs neither the
 * gateway nor a network. Nothing is in the app itself: a model is downloaded only when the user asks, into the app's
 * own storage, checked against its SHA-256, and can be deleted again.
 */
interface OnDeviceSpeech {
    val models: List<SpeechModelSpec>

    /** Every model's state by id. */
    val states: StateFlow<Map<String, SpeechModelState>>

    /** Why models can't run here; null when they can. */
    fun unsupported(): OnDeviceSpeechUnsupported?

    /** The phone is on a metered network (mobile data) right now, which a big download should warn about. */
    fun metered(): Boolean

    /** Bytes free where models are kept. */
    fun freeBytes(): Long

    fun installed(id: String): Boolean

    /** Starts downloading [id], or carries on from where it stopped; [states] follows it. */
    fun download(id: String)

    /** Stops a download; what's downloaded is kept for the next try. */
    fun cancel(id: String)

    /** Deletes [id]'s files, a part-downloaded one's too. */
    suspend fun delete(id: String)

    /**
     * What [pcm] (16 kHz mono) says, written down by model [id]; [language] is a Whisper code (`en`), null to detect
     * it. Throws when the model isn't installed or fails.
     */
    suspend fun transcribe(id: String, pcm: SpeechPcm, language: String?): String
}
