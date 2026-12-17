package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.voice.DictationTidyApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/** The Tidy up offer under the composer after a dictation, as it shows. */
data class TidyState(
    /** Tidy up is on offer: a dictation just wrote into the composer. */
    val offered: Boolean = false,
    val working: Boolean = false,
    /** What the composer held before it was tidied, for Undo. */
    val before: String? = null,
    val failed: Boolean = false,
) {
    val shown: Boolean get() = offered || working || before != null || failed
}

/**
 * Dictation clean-up: once a dictation has written into the composer, one tap has the gateway's model tidy the draft
 * (punctuation, false starts, fillers) before it's sent, and Undo puts it back. Nothing goes to the model unasked; the
 * offer goes once the draft is sent, or edited by hand.
 */
class DictationTidy(
    private val api: DictationTidyApi?,
    private val composer: TextFieldState,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(TidyState())
    val state: StateFlow<TidyState> = _state.asStateFlow()

    /** What the composer held when the offer was made, or the tidy put there: any other text withdraws it. */
    private var expected: String? = null
    private var job: Job? = null

    val available: Boolean get() = api != null

    /** A dictation wrote into the composer: Tidy up is offered for what's there now. */
    fun offer() {
        if (api == null) return
        job?.cancel()
        expected = composer.text.toString()
        _state.value = TidyState(offered = true)
    }

    /** The composer holds [text] now: the offer stays only while it's the text it was made for. */
    fun composerChanged(text: String) {
        if (expected != null && text != expected && !_state.value.working) dismiss()
    }

    fun tidy(gateway: GatewayUrl, profile: String?, runtimeSessionId: String?) {
        val api = api ?: return
        val before = composer.text.toString()
        if (before.isBlank() || _state.value.working) return
        _state.value = TidyState(working = true)
        job = scope.launch {
            val tidied = try {
                api.tidy(gateway, profile, runtimeSessionId, before)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // Typed over meanwhile: what's there now is theirs, and stays.
            if (composer.text.toString() != before) return@launch dismiss()
            if (tidied == null) {
                _state.value = TidyState(failed = true)
                expected = before
                return@launch
            }
            expected = tidied
            composer.setTextAndPlaceCursorAtEnd(tidied)
            _state.value = TidyState(before = before)
        }
    }

    fun undo() {
        val before = _state.value.before ?: return
        composer.setTextAndPlaceCursorAtEnd(before)
        dismiss()
    }

    fun dismiss() {
        job?.cancel()
        job = null
        expected = null
        _state.value = TidyState()
    }

    companion object {
        fun fromApp(composer: TextFieldState, scope: CoroutineScope): DictationTidy = DictationTidy(
            runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DictationTidyApi>() }.getOrNull(),
            composer,
            scope,
        )
    }
}
