package dev.hermeskotlin.ui.chat

import androidx.lifecycle.viewModelScope
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.voice.Listening2
import kotlinx.coroutines.launch

/** A dictated draft ([dictated], null when none) went out as [sent]: the names put right in it are learned. */
internal fun ChatViewModel.listening2Learn(dictated: String?, sent: String, prefs: AppSettings?) {
    if (dictated == null || prefs?.listen2LearnWords != true || dictated == sent) return
    viewModelScope.launch { Listening2.learn(dictated, sent, prefs) }
}
