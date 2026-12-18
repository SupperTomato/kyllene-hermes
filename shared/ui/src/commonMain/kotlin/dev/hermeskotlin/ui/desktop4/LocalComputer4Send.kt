package dev.hermeskotlin.ui.desktop4

import dev.hermeskotlin.core.desktop4.LOCAL_COMPUTER4_NOTE_TAG
import dev.hermeskotlin.core.desktop4.LocalComputer4Shells
import dev.hermeskotlin.core.desktop4.localComputer4ChatKey
import dev.hermeskotlin.core.desktop4.localComputer4Note
import dev.hermeskotlin.core.desktop4.localComputer4WithoutNote
import dev.hermeskotlin.core.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.koin.mp.KoinPlatform

/** The linked chats that were told how to ask for commands since the app started (the note goes once per chat). */
internal object LocalComputer4Notes {
    private val told = MutableStateFlow(emptySet<String>())

    fun needs(chat: String): Boolean = chat !in told.value

    fun told(chat: String) = told.update { it + chat }

    /** Linking again (a new token) tells it again with the next message. */
    fun forget(chat: String) = told.update { it - chat }
}

internal fun localComputer4Shells(): LocalComputer4Shells? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LocalComputer4Shells>() }.getOrNull()?.takeIf { it.available }

/**
 * [text] as it goes to Hermes: in a chat linked to this computer (commands on, a token for it), the first message
 * since linking or since the app started carries the note saying how to ask for commands; any other goes as written.
 */
fun localComputer4Outgoing(settings: AppSettings?, gateway: String?, profile: String?, sessionId: String?, text: String): String {
    if (settings == null || gateway == null || sessionId.isNullOrBlank() || text.isBlank()) return text
    val chat = localComputer4ChatKey(gateway, profile, sessionId)
    val token = settings.desktop4.tokenFor(chat) ?: return text
    if (!LocalComputer4Notes.needs(chat)) return text
    val shells = localComputer4Shells() ?: return text
    val note = runCatching { localComputer4Note(token, shells.machine, shells.forChat(chat).cwd) }.getOrNull() ?: return text
    LocalComputer4Notes.told(chat)
    return "$note\n\n$text"
}

/** What the bubble shows of an outgoing [text] carrying the note: the person's own words; null for any other. */
fun localComputer4Shown(text: String): String? =
    if (text.startsWith(LOCAL_COMPUTER4_NOTE_TAG)) localComputer4WithoutNote(text) else null
