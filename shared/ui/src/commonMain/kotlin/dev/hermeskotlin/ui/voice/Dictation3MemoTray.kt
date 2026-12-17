package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.chat.OutgoingAttachment
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** A voice memo waiting in the composer's tray: how long it is and how its words are coming on. */
data class StagedVoiceMemo(val id: String, val millis: Long, val words: MemoWords, val playing: Boolean)

enum class MemoWords {
    /** Settings has its words left out: the audio goes alone. */
    None,
    Writing,
    Written,

    /** The gateway couldn't write them down: Retry sends it again. */
    Failed,
}

/**
 * The voice memos in a chat's composer tray (VoiceMemos): each goes as an audio attachment ([addAttachment]) and, where
 * Settings › Voice says so, with its words written into the draft ([insertWords]) to look over and correct before Send.
 * Words written down are kept per memo, so a Retry never sends the same recording to be transcribed (and billed) twice.
 * A memo let go to send ([VoiceMemoEnd.Send]) goes ([sendNow]) once its words are in; if they can't be written down it
 * waits in the tray instead.
 */
class VoiceMemoTray(
    private val scope: CoroutineScope,
    private val audio: AudioApi?,
    private val player: SpeechPlayer,
    /** The open chat's gateway and profile; null with none open. */
    private val target: () -> Pair<GatewayUrl, String?>?,
    private val prefs: () -> AppSettings,
    attachments: StateFlow<List<OutgoingAttachment>>,
    private val addAttachment: (OutgoingAttachment) -> Unit,
    private val insertWords: (String) -> Unit,
    private val sendNow: () -> Unit,
) {
    private val memos = mutableMapOf<String, VoiceMemo>()
    private val words = MutableStateFlow<Map<String, MemoWords>>(emptyMap())
    private val playingId = MutableStateFlow<String?>(null)
    private var playJob: Job? = null

    /** Memos to send as soon as their words are in. */
    private val sendWhenWritten = mutableSetOf<String>()

    /** Words written down per memo, kept for the memo's life: a retry isn't transcribed (billed) again. */
    private val written = mutableMapOf<String, String>()

    /** The memos still in the tray, in its order. */
    val staged: StateFlow<List<StagedVoiceMemo>> = combine(attachments, words, playingId) { tray, words, playing ->
        tray.mapNotNull { file ->
            val memo = memos[file.id] ?: return@mapNotNull null
            StagedVoiceMemo(file.id, memo.millis, words[file.id] ?: MemoWords.None, playing == file.id)
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** A memo just recorded: into the tray, its words on their way where Settings has them. */
    fun take(memo: VoiceMemo) {
        val withWords = prefs().dictation3.memoWords && audio != null
        memos[memo.id] = memo
        words.update { it + (memo.id to if (withWords) MemoWords.Writing else MemoWords.None) }
        addAttachment(OutgoingAttachment(memo.id, memoName(memo), memo.mimeType, memo.bytes))
        if (!withWords) {
            if (memo.end == VoiceMemoEnd.Send) sendNow()
            return
        }
        if (memo.end == VoiceMemoEnd.Send) sendWhenWritten += memo.id
        transcribe(memo.id)
    }

    /** Writes [id]'s words down (again, after a failure); words already written down are only put back. */
    fun transcribe(id: String) {
        val memo = memos[id] ?: return
        written[id]?.let { done ->
            words.update { it + (id to MemoWords.Written) }
            if (done.isNotBlank()) insertWords(done)
            return
        }
        val (gateway, profile) = target() ?: return failed(id)
        val api = audio ?: return failed(id)
        words.update { it + (id to MemoWords.Writing) }
        scope.launch {
            val result = (api.transcribe(gateway, memo.bytes, memo.mimeType, profile) as? ApiResult.Success)?.value?.trim()
                ?: return@launch failed(id)
            written[id] = result
            // Gone from the tray meanwhile (sent or taken out): its words aren't wanted.
            if (id !in memos) return@launch
            words.update { it + (id to MemoWords.Written) }
            if (result.isNotBlank()) insertWords(result)
            if (sendWhenWritten.remove(id)) sendNow()
        }
    }

    /** Plays [id]'s recording, or stops it when it's the one playing. */
    fun play(id: String) {
        playJob?.cancel()
        if (playingId.value == id) {
            playingId.value = null
            return
        }
        val memo = memos[id] ?: return
        playingId.value = id
        playJob = scope.launch {
            try {
                player.play(SpokenAudio(memo.bytes, memo.mimeType))
            } finally {
                playingId.compareAndSet(id, null)
            }
        }
    }

    /** The memo left the tray (taken out, or sent with the message). */
    fun forget(id: String) {
        if (playingId.value == id) {
            playJob?.cancel()
            playingId.value = null
        }
        memos.remove(id)
        sendWhenWritten.remove(id)
        written.remove(id)
        words.update { it - id }
    }

    /** Another chat took the composer: no memo here is this tray's any more. */
    fun clear() {
        for (id in memos.keys.toList()) forget(id)
    }

    /** Whether [ids] (the tray sent) held a memo: what went with them was spoken. */
    fun anyIn(ids: Collection<String>): Boolean = ids.any { it in memos }

    private fun failed(id: String) {
        sendWhenWritten.remove(id)
        words.update { if (id in it) it + (id to MemoWords.Failed) else it }
    }

    private fun memoName(memo: VoiceMemo) = "voice-memo-${memo.id.takeLast(6)}.wav"
}
