package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.settings.BlobFile
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.serialization.Serializable

/**
 * A voice message recorded in parts: which chat it's for, how many parts, and its audio, [LIVE_SAMPLE_RATE] mono 16-bit
 * PCM, the parts one after another.
 */
class VoiceDraft(val chat: String, val parts: Int, val pcm: ByteArray) {
    /** How long it plays. */
    val millis: Long get() = pcm.size / 2 * 1_000L / LIVE_SAMPLE_RATE
}

@Serializable
private data class VoiceDraftInfo(val chat: String, val parts: Int, val bytes: Int)

/**
 * The voice message draft, kept on the device until it's sent or discarded, so leaving the chat or the app doesn't lose
 * it. One at a time: its audio in a file of its own ([file], too big for the key/value store), which chat it's for in
 * [store]. A file that doesn't match what was noted (a write cut short) is no draft.
 */
class VoiceDraftStore(private val file: BlobFile, private val store: KeyValueStore) {

    suspend fun load(): VoiceDraft? {
        val info = store.get(KEY)?.let { runCatching { HermesJson.decodeFromString(VoiceDraftInfo.serializer(), it) }.getOrNull() } ?: return null
        val pcm = runCatching { file.read() }.getOrNull() ?: return null
        if (pcm.size != info.bytes) return null
        return VoiceDraft(info.chat, info.parts, pcm)
    }

    suspend fun save(draft: VoiceDraft) {
        // The audio first: a note that names more than the file holds reads as no draft, never as half of one.
        file.write(draft.pcm)
        store.put(KEY, HermesJson.encodeToString(VoiceDraftInfo.serializer(), VoiceDraftInfo(draft.chat, draft.parts, draft.pcm.size)))
    }

    suspend fun discard() {
        store.remove(KEY)
        runCatching { file.delete() }
    }

    companion object {
        private const val KEY = "voice.draft.v1"

        /** Ten minutes of it, as long as one message is let be. */
        const val MAX_MILLIS = 10 * 60_000L
    }
}
