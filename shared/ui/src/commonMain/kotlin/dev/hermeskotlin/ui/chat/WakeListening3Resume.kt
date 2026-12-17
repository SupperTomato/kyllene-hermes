package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.voice.VoiceChatState
import dev.hermeskotlin.ui.voice.VoicePhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The resume phrase (R3-25-4, after offlinehacker/hermes-android-assistant's ConversationBookmarks, MIT): a second
 * wake phrase reopens the chat of the last voice chat that ended cleanly after Hermes answered, and starts its voice
 * again. Only that chat's stored id is kept, per gateway and profile, and only while the resume phrase is on.
 */

/** Where a gateway's and profile's last voice chat is kept in [dev.hermeskotlin.core.settings.WakeListening3Settings.resumeBookmarks]. */
fun wakeListening3ResumeKey(gateway: String, profile: String?): String = gateway + (profile?.let { "#$it" } ?: "")

/**
 * Follows one voice chat from its start ([voice] leaving Off within [startWithinMs]) to its end, and returns the
 * stored chat to bookmark: only when Hermes finished a turn meanwhile ([chat] ran and stopped) and the voice chat
 * ended without an error. Null otherwise.
 */
internal suspend fun wakeListening3CleanEnd(
    voice: StateFlow<VoiceChatState>,
    chat: StateFlow<ChatState>,
    startWithinMs: Long = RESUME_START_WITHIN_MS,
): String? {
    withTimeoutOrNull(startWithinMs) { voice.first { it.phase != VoicePhase.Off } } ?: return null
    var running = false
    var answered = false
    var ended: Pair<VoiceChatState, ChatState>? = null
    combine(voice, chat) { v, c -> v to c }.first { (v, c) ->
        if (c.running) running = true else if (running) answered = true
        (v.phase == VoicePhase.Off).also { if (it) ended = v to c }
    }
    val (v, c) = ended ?: return null
    return c.storedSessionId?.takeIf { answered && v.error == null }
}

/**
 * Bookmarks the chat of the voice chat about to start in [scope] once it ends cleanly, for the resume phrase; nothing
 * while the resume phrase is off.
 */
internal fun wakeListening3BookmarkVoiceChat(
    scope: CoroutineScope,
    voice: StateFlow<VoiceChatState>,
    chat: StateFlow<ChatState>,
    settings: SettingsStore,
    gateway: String,
    profile: String?,
) {
    if (settings.settings.value?.wakeListening3?.wakeResume != true) return
    scope.launch {
        val id = wakeListening3CleanEnd(voice, chat) ?: return@launch
        val key = wakeListening3ResumeKey(gateway, profile)
        settings.update { now ->
            if (!now.wakeListening3.wakeResume) now
            else now.copy(wakeListening3 = now.wakeListening3.copy(resumeBookmarks = now.wakeListening3.resumeBookmarks + (key to id)))
        }
    }
}

private const val RESUME_START_WITHIN_MS = 30_000L
