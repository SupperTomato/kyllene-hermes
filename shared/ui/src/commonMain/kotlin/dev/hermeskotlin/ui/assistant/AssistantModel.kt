package dev.hermeskotlin.ui.assistant

import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.settings.AssistantModelChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Gives a new chat the digital assistant opened the model and thinking level set for it (Settings › Voice ›
 * Assistant model), so quick spoken questions answer fast on a small model while normal chats keep theirs. A new
 * chat only remembers them for its `session.create`, so this costs no call and is done before the first send.
 * Nothing when no model is set.
 */
internal fun ChatSession.applyAssistantModel(choice: AssistantModelChoice?, scope: CoroutineScope) {
    val model = choice?.model?.takeIf { it.isNotBlank() } ?: return
    val provider = choice.provider?.takeIf { it.isNotBlank() } ?: return
    // Undispatched: a new chat's pick is only a state change, done before this returns and before any send.
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        setModel(model, provider)
        choice.effort?.takeIf { it.isNotBlank() }?.let { setReasoningEffort(it) }
    }
}
