package dev.hermeskotlin.core.livenotes

import dev.hermeskotlin.core.settings.BlobFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Live notes' two follow-ups from round 2 (live-calls3 FU-1, FU-3): it takes turns with a voice chat for the one
 * microphone (after Hermes Companion's LectureService, MIT, which gives the microphone up and takes it back), and its
 * notes are kept on the device until they're cleared.
 */

/**
 * Who has the microphone besides Live notes: a voice chat or live call [claim]s it while it runs, and Live notes pauses
 * until every claim is let go. Live notes says whether it's recording now ([recording]), so a chat can wait for it to
 * let go of a recorder they share (the desktop's).
 */
object LiveNotesMic {
    private val holders = MutableStateFlow(emptySet<Any>())
    private val _recording = MutableStateFlow(false)

    /** Something else has the microphone. */
    val taken: StateFlow<Boolean> get() = takenFlow
    private val takenFlow = MutableStateFlow(false)

    /** Live notes has a recording going now. */
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    fun claim(owner: Any) {
        holders.update { it + owner }
        takenFlow.value = holders.value.isNotEmpty()
    }

    fun release(owner: Any) {
        holders.update { it - owner }
        takenFlow.value = holders.value.isNotEmpty()
    }

    internal fun recording(on: Boolean) {
        _recording.value = on
    }
}

/** The notes as kept on the device: no audio, only the words, cards and outline. */
@Serializable
internal data class LiveNotesKept(
    val sentences: List<String> = emptyList(),
    val cards: List<KeptCard> = emptyList(),
    val outline: String = "",
    val context: String = "",
    val cardsUpTo: Int = 0,
    val outlineUpTo: Int = 0,
    val listenedMs: Long = 0,
    val begunAt: Long? = null,
) {
    @Serializable
    data class KeptCard(val type: String, val text: String, val atMs: Long)

    fun doc(): LiveNotesDoc = LiveNotesDoc(
        sentences = sentences,
        cards = cards.mapNotNull { card -> LiveNotesCardType.entries.firstOrNull { it.key == card.type }?.let { LiveNotesCard(it, card.text, card.atMs) } },
        outline = outline,
        context = context,
        cardsUpTo = cardsUpTo,
        outlineUpTo = outlineUpTo,
    )

    companion object {
        fun of(state: LiveNotesState): LiveNotesKept = LiveNotesKept(
            sentences = state.doc.sentences,
            cards = state.doc.cards.map { KeptCard(it.type.key, it.text, it.atMs) },
            outline = state.doc.outline,
            context = state.doc.context,
            cardsUpTo = state.doc.cardsUpTo,
            outlineUpTo = state.doc.outlineUpTo,
            listenedMs = state.listenedMs,
            begunAt = state.begunAt,
        )
    }
}

/**
 * Live notes kept in the app's private storage ([file]) as they go, read back after a restart, deleted with Clear.
 * Not part of the settings backup or any sync, and never sent anywhere.
 */
class LiveNotesStore(private val file: BlobFile) {
    internal suspend fun load(): LiveNotesKept? = runCatching {
        file.read()?.decodeToString()?.let { json.decodeFromString(LiveNotesKept.serializer(), it) }
    }.getOrNull()

    internal suspend fun save(kept: LiveNotesKept) {
        runCatching { file.write(json.encodeToString(LiveNotesKept.serializer(), kept).encodeToByteArray()) }
    }

    internal suspend fun delete() {
        runCatching { file.delete() }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** The gap a voice chat left in the notes' transcript: "⏸ 2:05", the length of the pause. */
internal fun liveNotesGapMarker(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "⏸ ${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
