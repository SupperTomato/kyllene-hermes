package dev.hermeskotlin.ui.entry3

import com.composables.icons.lucide.ScrollText
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Reply
import dev.hermeskotlin.designsystem.components.SectionLabel
import dev.hermeskotlin.designsystem.components.SuggestionChip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.chat.ComposeDraft
import dev.hermeskotlin.core.chat.DraftStart
import dev.hermeskotlin.core.entry3.Entry3ShareAction
import dev.hermeskotlin.core.entry3.entry3ShareMessage
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.AppViewModel
import dev.hermeskotlin.ui.assistant.ScreenCapture
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The app's settings when Koin has them (the app), else none (previews, tests): rows that need them hide. */
@Composable
internal fun rememberEntry3Settings(): AppSettings? {
    val store = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<SettingsStore>() }.getOrNull() } ?: return null
    val settings by store.settings.collectAsState()
    return settings
}

/** A share's one-tap action (R3-15-9, R3-17-13): what was shared goes at once, after its instruction, in a new chat. */
fun entry3ShareQuick(app: AppViewModel, action: Entry3ShareAction) {
    val draft = app.sharePicker.value ?: return
    app.dismissShare()
    app.newChat(entry3QuickDraft(draft, action))
}

/** [draft] with [action]'s instruction on top, sent once its new chat is connected. */
fun entry3QuickDraft(draft: ComposeDraft, action: Entry3ShareAction): ComposeDraft = ComposeDraft(
    text = entry3ShareMessage(action, draft.text, draft.attachments.size),
    attachments = draft.attachments,
    notice = draft.notice,
    start = DraftStart.Send,
)

private val SHARE_LABELS: Map<Entry3ShareAction, StringResource> = mapOf(
    Entry3ShareAction.Summarize to Res.string.ea3_share_summarize,
    Entry3ShareAction.Related to Res.string.ea3_share_related,
    Entry3ShareAction.Task to Res.string.ea3_share_task,
    Entry3ShareAction.Remind to Res.string.ea3_share_remind,
    Entry3ShareAction.Watch to Res.string.ea3_share_watch,
    Entry3ShareAction.Remember to Res.string.ea3_share_remember,
)

/**
 * The share sheet's row of actions, above its chats: each sends the share at once in a new chat (a paid turn, as any
 * message). Hidden while Settings › Triggers and shortcuts › Share actions is off.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Entry3ShareActionsRow(onAction: (Entry3ShareAction) -> Unit) {
    val settings = rememberEntry3Settings() ?: return
    if (!settings.entryAutomation3.shareQuickActions) return
    SectionLabel(
        stringResource(Res.string.ea3_share_actions_label),
        Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 6.dp),
    )
    // Wrapped, not scrolled: in a scrolling row a design-system button's label shrinks to one letter.
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Entry3ShareAction.entries.forEach { action ->
            SuggestionChip(stringResource(SHARE_LABELS.getValue(action)), onClick = { onAction(action) })
        }
    }
}

/** The prompts the assistant panel's chips send about the screen (R3-3-10); the screen goes with them. */
enum class Entry3PanelChip(val prompt: String) {
    Summarize("Summarize what's on my screen."),
    Explain("Explain what's on my screen in plain words."),
    Reply("Help me reply to what's on my screen: draft a short reply I can paste, in the same language."),
}

/**
 * The assistant panel's Summarize, Explain this and Help me reply, for the first question about a screen that came through. Each puts
 * its prompt in the composer, takes the screen along and sends. Hidden while Settings › Panel chips is off, once the
 * chat has a question, and when no screen came.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Entry3PanelChipsRow(chat: ChatState, screen: ScreenCapture, connected: Boolean, onAsk: (String) -> Unit) {
    val settings = rememberEntry3Settings() ?: return
    if (!settings.entryAutomation3.panelChips || chat.hasConversation || !connected) return
    if (screen.items.isEmpty() && screen.screenshot == null) return
    // Luna's suggestion chips (a gold outline), wrapped so a long language never pushes one off the panel.
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Entry3PanelChip.entries.forEach { chip ->
            val name = stringResource(
                when (chip) {
                    Entry3PanelChip.Summarize -> Res.string.ea3_chip_summarize
                    Entry3PanelChip.Explain -> Res.string.ea3_chip_explain
                    Entry3PanelChip.Reply -> Res.string.ea3_chip_reply
                },
            )
            SuggestionChip(
                name,
                onClick = { onAsk(chip.prompt) },
                icon = when (chip) {
                    Entry3PanelChip.Summarize -> Lucide.ScrollText
                    Entry3PanelChip.Explain -> Lucide.Lightbulb
                    Entry3PanelChip.Reply -> Lucide.Reply
                },
            )
        }
    }
}

/** What a chip does in the panel: its prompt in the composer, the screen taken along, sent. */
internal fun entry3AskAboutScreen(composer: androidx.compose.foundation.text.input.TextFieldState, includeScreen: (Boolean) -> Unit, send: () -> Unit, prompt: String) {
    composer.setTextAndPlaceCursorAtEnd(prompt)
    includeScreen(true)
    send()
}
