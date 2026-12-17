package dev.hermeskotlin.ui.chat

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.voice.Listening2
import kotlinx.coroutines.launch

/**
 * Whether a chat's dictation is sent as soon as it's written down: Settings follows the profile's `voice.submit_mode`
 * ([AppSettings.listen2FollowSubmitMode]) and the profile's says `direct`, as last read. Not read yet, it waits in the
 * draft, as it always did.
 */
internal fun listening2SendsDictation(prefs: AppSettings, target: ChatTarget): Boolean =
    prefs.listen2FollowSubmitMode && Listening2.gatewaySettings(target.gateway.gatewayUrl, target.profile)?.submitDirect == true

/** A dictated draft ([dictated], null when none) went out as [sent]: the names put right in it are learned. */
internal fun ChatViewModel.listening2Learn(dictated: String?, sent: String, prefs: AppSettings?) {
    if (dictated == null || prefs?.listen2LearnWords != true || dictated == sent) return
    viewModelScope.launch { Listening2.learn(dictated, sent, prefs) }
}
