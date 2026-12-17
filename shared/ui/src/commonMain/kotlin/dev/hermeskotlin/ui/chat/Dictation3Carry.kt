package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.ui.voice.DictationState
import dev.hermeskotlin.ui.voice.Listening2
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/**
 * One composer dictation's destination, read once as it starts: the chat it was started in. Its words go there even
 * when another chat or a page is open by the time they're written down (Orca's mobile dictation destination).
 */
internal class Dictation3Binding(
    val origin: ChatTarget,
    /** The chat's name as the dictation started, for the pill; null for a new chat. */
    val title: String?,
    typed: String,
) {
    /** What was typed before the dictation; the words so far follow it in the composer. */
    var typed: String = typed
        private set

    /** The composer as the dictation last left it. */
    var shown: String = typed

    /** The composer holds this chat's draft with the words so far in it: false once another chat took the composer. */
    var attached: Boolean = true

    /** The saved draft the words land in while away: the chat's stored session (null: a new chat's) when it was left. */
    var draftChat: String? = origin.storedSessionId

    /** Back in its chat: the words so far start again after what the composer holds now. */
    fun reattach(composer: String) {
        typed = composer
        shown = composer
        attached = true
    }
}

/** The dictation the pill shows: going on, or failed, for [target]'s chat. */
data class Dictation3Away(val target: ChatTarget, val title: String?)

/**
 * A chat's dictation carried on when the chat is left (Settings › Voice › Keep dictating when you leave the chat). The
 * chat's view model runs the dictation; this keeps where its words go ([binding]) and what the floating pill shows
 * ([away]). [onWords] puts words written down by the pill's Retry where the dictation's own would have gone.
 */
class Dictation3Carry internal constructor(
    private val scope: CoroutineScope,
    private val prefs: () -> AppSettings,
    private val onWords: (Dictation3Binding, String) -> Unit,
) {
    private val _away = MutableStateFlow<Dictation3Away?>(null)

    /** The dictation started last, until it ends with its words or is let go. */
    val away: StateFlow<Dictation3Away?> = _away.asStateFlow()

    internal var binding: Dictation3Binding? = null
        private set

    /** A dictation starts in [origin] with [typed] in the composer. */
    internal fun begin(origin: ChatTarget, title: String?, typed: String): Dictation3Binding =
        Dictation3Binding(origin, title, typed).also {
            binding = it
            _away.value = Dictation3Away(origin, title)
        }

    /** [bound]'s dictation is over: its words landed, or it was cancelled. */
    internal fun end(bound: Dictation3Binding) {
        if (binding !== bound) return
        binding = null
        _away.value = null
    }

    /** The pill's ✕ on a failed dictation: it's let go. */
    fun dismiss() {
        binding?.let(::end)
    }

    /** Whether a recording of the dictation is kept on the device (DictationClips), so Retry can write it down. */
    fun retryable(): Flow<Boolean> {
        val away = _away.value ?: return flowOf(false)
        val clips = Listening2.clips() ?: return flowOf(false)
        return clips.offered(away.target.gateway.gatewayUrl.value, away.target.profile).map { it.isNotEmpty() }
    }

    /** The pill's Retry: the newest kept recording for the dictation's gateway and profile goes up again. */
    fun retry() {
        val bound = binding ?: return
        val clips = Listening2.clips() ?: return
        val audio = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<AudioApi>() }.getOrNull() ?: return
        val gateway = bound.origin.gateway.gatewayUrl
        val profile = bound.origin.profile
        scope.launch {
            val clip = clips.offered(gateway.value, profile).first().firstOrNull() ?: return@launch
            val result = clips.retry(clip) { bytes, mime -> audio.transcribe(gateway, bytes, mime, profile) } ?: return@launch
            if (result !is ApiResult.Success || result.value.isBlank()) return@launch
            onWords(bound, Listening2.finish(result.value, prefs()))
            clips.delete(clip.id)
            end(bound)
        }
    }
}

/** [spoken] after [base] in a draft, a space apart. */
internal fun dictation3Joined(base: String, spoken: String): String = if (base.isBlank()) spoken else "${base.trimEnd()} $spoken"

/** The same chat, whatever its read position or the draft it came with, as the chat's view model counts it. */
internal fun dictation3SameChat(a: ChatTarget, b: ChatTarget): Boolean =
    if (a.storedSessionId == null && b.storedSessionId == null) {
        a.copy(cwd = null, draft = null, readUpTo = null) == b.copy(cwd = null, draft = null, readUpTo = null)
    } else {
        a.copy(readUpTo = null, draft = null) == b.copy(readUpTo = null, draft = null)
    }

/**
 * Whether the floating pill shows: a dictation is going on (or failed) for [away]'s chat, and that chat isn't the one in
 * front ([open], shown when [inFront]).
 */
internal fun dictation3PillShown(away: Dictation3Away?, dictation: DictationState, open: ChatTarget?, inFront: Boolean): Boolean {
    if (away == null || !dictation.active && dictation.error == null) return false
    return !(inFront && open != null && dictation3SameChat(open, away.target))
}
