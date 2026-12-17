package dev.hermeskotlin.ui.chats3

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.BookmarkMinus
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.PinOff
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.chats3.PinnedMessage
import dev.hermeskotlin.core.chats3.PinnedMessagesStore
import dev.hermeskotlin.core.chats3.SavedMessagesStore
import dev.hermeskotlin.core.chats3.chatPinKey
import dev.hermeskotlin.core.chats3.pinnableText
import dev.hermeskotlin.core.chats3.resolvePins
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.RowMenuItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Saving and pinning the open chat's messages ([SavedMessagesStore], [PinnedMessagesStore]). Only a stored chat's: a
 * new one has nothing to find them again by until its first message is sent.
 */
@Stable
class Chats3MessageMarks internal constructor(
    val gateway: String,
    val profile: String?,
    val sessionId: String,
    val chatTitle: String?,
    internal val saved: SavedMessagesStore,
    internal val pins: PinnedMessagesStore,
    private val scope: CoroutineScope,
) {
    val pinKey: String get() = chatPinKey(gateway, profile, sessionId)

    fun toggleSaved(message: ChatMessage) {
        val text = pinnableText(message) ?: return
        scope.launch {
            if (saved.isSaved(gateway, sessionId, message.key)) saved.unsave(gateway, sessionId, message.key)
            else saved.save(gateway, profile, sessionId, chatTitle, message.key, if (message is ChatMessage.User) "user" else "assistant", text)
        }
    }

    fun togglePinned(message: ChatMessage) {
        scope.launch { pins.toggle(pinKey, message) }
    }

    fun unpin(pin: PinnedMessage) {
        scope.launch { pins.unpin(pinKey, pin) }
    }
}

val LocalChats3MessageMarks = staticCompositionLocalOf<Chats3MessageMarks?> { null }

/** The marks for the open chat; null for a new chat, or where the stores aren't there (previews, tests). */
@Composable
fun rememberChats3MessageMarks(gateway: String, profile: String?, sessionId: String?, chatTitle: String?): Chats3MessageMarks? {
    val scope = rememberCoroutineScope()
    val stores = remember {
        val koin = runCatching { KoinPlatform.getKoinOrNull() }.getOrNull()
        val saved = koin?.getOrNull<SavedMessagesStore>()
        val pins = koin?.getOrNull<PinnedMessagesStore>()
        if (saved != null && pins != null) saved to pins else null
    } ?: return null
    if (sessionId == null) return null
    return remember(gateway, profile, sessionId, chatTitle, stores) {
        scope.launch {
            stores.first.load()
            stores.second.load()
        }
        Chats3MessageMarks(gateway, profile, sessionId, chatTitle, stores.first, stores.second, scope)
    }
}

/** The Save and Pin rows of [message]'s menu: its More menu under a reply, its long-press menu on a prompt. */
@Composable
internal fun chats3MessageItems(message: ChatMessage): List<RowMenuItem> {
    val marks = LocalChats3MessageMarks.current ?: return emptyList()
    if (pinnableText(message) == null) return emptyList()
    val saved by marks.saved.saved.collectAsState()
    val pins by marks.pins.pins.collectAsState()
    val isSaved = saved.any { it.gateway == marks.gateway && it.sessionId == marks.sessionId && it.messageKey == message.key }
    val isPinned = resolvePins(pins[marks.pinKey].orEmpty(), listOf(message)).any { it.second != null }
    val saveLabel = stringResource(if (isSaved) Res.string.chats3_unsave_message else Res.string.chats3_save_message)
    val pinLabel = stringResource(if (isPinned) Res.string.chats3_unpin_message else Res.string.chats3_pin_message)
    return listOf(
        RowMenuItem(saveLabel, if (isSaved) Lucide.BookmarkMinus else Lucide.Bookmark) { marks.toggleSaved(message) },
        RowMenuItem(pinLabel, if (isPinned) Lucide.PinOff else Lucide.Pin) { marks.togglePinned(message) },
    )
}

private val NoPins = MutableStateFlow<Map<String, List<PinnedMessage>>>(emptyMap())

/**
 * The open chat's pinned messages, in a strip over the top of the transcript: folded to a count, opened to a line per
 * pin that jumps to it. A pin whose message isn't loaded (an older page) says so.
 */
@Composable
fun Chats3PinnedStrip(messages: List<ChatMessage>, listState: LazyListState, modifier: Modifier = Modifier, onJump: () -> Unit) {
    val marks = LocalChats3MessageMarks.current
    val all by (marks?.pins?.pins ?: NoPins).collectAsState()
    val pins = marks?.let { all[it.pinKey] }.orEmpty()
    if (marks == null || pins.isEmpty()) return
    val resolved = remember(pins, messages) { resolvePins(pins, messages) }
    var open by rememberSaveable(marks.pinKey) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(
        modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .background(Theme[colors][surface], shape).border(1.dp, Theme[colors][stroke], shape).animateContentSize(),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 36.dp).clickable { open = !open }.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnstyledIcon(Lucide.Pin, contentDescription = null, tint = Theme[colors][accent], modifier = Modifier.size(14.dp))
            val first = resolved.first()
            Text(
                if (open) stringResource(Res.string.chats3_pinned_count, pins.size) else first.first.opening,
                style = Theme[typography][bodySmall],
                color = Theme[colors][text],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!open && pins.size > 1) Text("+${pins.size - 1}", style = Theme[typography][caption], color = Theme[colors][textMuted])
            UnstyledIcon(if (open) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = stringResource(Res.string.chats3_pinned_toggle), tint = Theme[colors][textMuted], modifier = Modifier.size(14.dp))
        }
        if (open) {
            resolved.asReversed().forEach { (pin, index) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp)
                        .clickable(enabled = index != null) {
                            onJump()
                            open = false
                            scope.launch { listState.animateScrollToItem(index ?: return@launch) }
                        }
                        .padding(start = 34.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(pin.opening, style = Theme[typography][bodySmall], color = Theme[colors][if (index != null) text else textMuted], maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (index == null) Text(stringResource(Res.string.chats3_pinned_not_loaded), style = Theme[typography][caption], color = Theme[colors][textMuted])
                    }
                    IconButton(Lucide.X, contentDescription = stringResource(Res.string.chats3_unpin_message), onClick = { marks.unpin(pin) }, iconSize = 14.dp)
                }
            }
        }
    }
}
