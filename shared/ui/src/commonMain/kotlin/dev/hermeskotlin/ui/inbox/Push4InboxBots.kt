package dev.hermeskotlin.ui.inbox

import dev.hermeskotlin.designsystem.components.*
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.inbox.InboxRun
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.admin.LunaHermesNotice
import dev.hermeskotlin.ui.admin.LunaHermesTone
import dev.hermeskotlin.ui.bots.BotAvatar
import dev.hermeskotlin.ui.bots.LocalBotFaces
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** A bot's pill above the Inbox: its profile, how many of its reports there are and how many are unread. */
data class Push4BotChip(val bot: String, val runs: Int, val unread: Int)

/** One pill per bot with reports here, the bot that reported last first. */
fun push4BotChips(runs: List<InboxRun>, isUnread: (InboxRun) -> Boolean): List<Push4BotChip> =
    runs.groupBy { it.bot }
        .map { (bot, ofBot) -> Push4BotChip(bot, ofBot.size, ofBot.count(isUnread)) to ofBot.maxOf { it.at } }
        .sortedByDescending { it.second }
        .map { it.first }

/** A profile as the Inbox names it: `@work`. */
fun push4BotLabel(bot: String): String = "@$bot"

/**
 * All bots, then a pill per bot (its face, @profile and unread count), in a row that scrolls sideways: shown once
 * reports of more than one bot are here (R4-4-2). Picking one narrows the folders, chips and list to it.
 */
@Composable
internal fun Push4InboxBotRow(state: InboxUiState, onSelect: (String?) -> Unit) {
    if (!state.manyBots) return
    val chips = push4BotChips(state.runs, state::isUnread)
    val selected = state.shownBot
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Push4BotPill(stringResource(Res.string.port4_push4_all_bots), null, selected == null, state.runs.count(state::isUnread)) { onSelect(null) }
        chips.forEach { chip ->
            Push4BotPill(push4BotLabel(chip.bot), chip.bot, selected == chip.bot, chip.unread) { onSelect(chip.bot) }
        }
    }
}

@Composable
private fun Push4BotPill(name: String, bot: String?, selected: Boolean, unread: Int, onClick: () -> Unit) {
    val ink = if (selected) Theme[colors][onAccent] else Theme[colors][text]
    val unreadWords = if (unread > 0) stringResource(Res.string.port4_push4_bot_unread, name, unread) else name
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .background(if (selected) Theme[colors][accent] else Theme[colors][surface2], CircleShape)
            .border(1.dp, if (selected) Theme[colors][accentStroke] else Theme[colors][stroke], CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = unreadWords
            }
            .padding(start = if (bot != null) 6.dp else 14.dp, end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (bot != null) Push4BotFace(bot, 24.dp)
        Text(name, style = Theme[typography][label], color = ink)
        if (unread > 0) {
            Box(
                Modifier.defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                    .background(if (selected) Theme[colors][onAccent] else Theme[colors][accentSoft], CircleShape)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(unread.toString(), style = Theme[typography][caption].copy(fontWeight = FontWeight.SemiBold), color = if (selected) Theme[colors][accent] else Theme[colors][accentText])
            }
        }
    }
}

/** [bot]'s face as the rest of Luna draws it: its picture or chosen look when the roster has it, else its stock face. */
@Composable
internal fun Push4BotFace(bot: String, size: Dp, modifier: Modifier = Modifier) {
    val faces = LocalBotFaces.current
    val known = faces.find(bot) ?: Bot(name = bot)
    BotAvatar(known, faces.picture(known), modifier = modifier, size = size)
}

/** A warning callout per bot whose Inbox couldn't be read on the last look; the other bots' reports still list. */
@Composable
internal fun Push4InboxProfileErrors(errors: Map<String, String>, onRetry: () -> Unit) {
    if (errors.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = LunaFeedEdge, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        errors.entries.sortedBy { it.key }.forEach { (bot, why) ->
            LunaHermesNotice(Lucide.TriangleAlert, stringResource(Res.string.port4_push4_bot_inbox_failed, push4BotLabel(bot), why), LunaHermesTone.Warn) {
                Button(stringResource(Res.string.chat_retry), onClick = onRetry, variant = ButtonVariant.Secondary, size = ButtonSize.Small, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
    }
}
