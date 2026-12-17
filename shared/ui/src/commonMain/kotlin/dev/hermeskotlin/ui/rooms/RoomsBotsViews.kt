package dev.hermeskotlin.ui.rooms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Users
import com.composeunstyled.DropdownMenuPanelScope
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.rooms.ROOM_BOT_ROUNDS_CHOICES
import dev.hermeskotlin.core.rooms.ROOM_BOT_ROUNDS_OFF
import dev.hermeskotlin.core.rooms.ROOM_MAX_BOT_MESSAGES_PER_SEND
import dev.hermeskotlin.core.rooms.ROOM_MEMBER_RANGE
import dev.hermeskotlin.core.rooms.RoomAttachment
import dev.hermeskotlin.core.rooms.RoomContext
import dev.hermeskotlin.core.rooms.RoomLine
import dev.hermeskotlin.core.rooms.RoomMember
import dev.hermeskotlin.core.rooms.RoomPendingAction
import dev.hermeskotlin.core.rooms.RoomRouting
import dev.hermeskotlin.core.rooms.RoomsBotsNote
import dev.hermeskotlin.core.rooms.roomMemberEdit
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.bots.BotAvatar
import dev.hermeskotlin.ui.chat.rememberMediaActions
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** What rooms-bots' part of a room's menu has open. */
internal sealed interface RoomsBotsAsk {
    data object Settings : RoomsBotsAsk
    data object Members : RoomsBotsAsk
    data object Rounds : RoomsBotsAsk
    data class Discard(val action: RoomPendingAction) : RoomsBotsAsk
}

/** The open room's controls for lines drawn deeper in the screen (a user line's files). */
internal class RoomsBotsLocal(val actions: RoomsBotsActions, val extras: RoomExtras)

internal val LocalRoomsBots = compositionLocalOf<RoomsBotsLocal?> { null }

/** Rooms-bots' rows in a room's menu: settings and members where the gateway has them, and the bot rounds. */
@Composable
internal fun DropdownMenuPanelScope.RoomsBotsMenuActions(extras: RoomExtras, onAsk: (RoomsBotsAsk) -> Unit) {
    if (extras.contextSupported) MenuAction(stringResource(Res.string.roomsbots_settings), Lucide.SlidersHorizontal) { onAsk(RoomsBotsAsk.Settings) }
    if (extras.membersMethod != null) MenuAction(stringResource(Res.string.roomsbots_members), Lucide.Users) { onAsk(RoomsBotsAsk.Members) }
    MenuAction(
        if (extras.maxRounds <= ROOM_BOT_ROUNDS_OFF) stringResource(Res.string.roomsbots_rounds_menu_off)
        else stringResource(Res.string.roomsbots_rounds_menu, extras.maxRounds),
        Lucide.Repeat,
    ) { onAsk(RoomsBotsAsk.Rounds) }
}

/** The dialog for [ask]: room settings, members, bot rounds, or a Discard to confirm. */
@Composable
internal fun RoomsBotsDialogs(ask: RoomsBotsAsk?, room: OpenRoom, bots: List<Bot>, actions: RoomsBotsActions, onDismiss: () -> Unit) {
    when (ask) {
        RoomsBotsAsk.Settings -> RoomSettingsDialog(room, onDismiss) { purpose, notes, routing, lead ->
            onDismiss()
            actions.saveSettings(purpose, notes, routing, lead)
        }
        RoomsBotsAsk.Members -> RoomMembersDialog(room, bots, onDismiss) { picked ->
            onDismiss()
            actions.updateMembers(picked)
        }
        RoomsBotsAsk.Rounds -> RoomRoundsDialog(room.extras.maxRounds, onDismiss) { rounds ->
            onDismiss()
            actions.setMaxRounds(rounds)
        }
        is RoomsBotsAsk.Discard -> Dialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = stringResource(Res.string.roomsbots_discard_title),
            message = stringResource(Res.string.roomsbots_discard_detail),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.roomsbots_discard), onClick = { onDismiss(); actions.discard(ask.action) }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
            },
        )
        null -> Unit
    }
}

/** The room's purpose, shared notes and who answers; Save first says what changes, then sends it. */
@Composable
private fun RoomSettingsDialog(room: OpenRoom, onDismiss: () -> Unit, onSave: (String, String, String, String?) -> Unit) {
    val current = room.extras.context ?: RoomContext()
    val purpose = rememberTextFieldState(current.purpose)
    val notes = rememberTextFieldState(current.notes)
    var routing by remember { mutableStateOf(current.routing) }
    var lead by remember { mutableStateOf(current.leadMemberId.ifBlank { room.room.members.firstOrNull()?.memberId.orEmpty() }) }
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(room.room.roomId) {
        purpose.setTextAndPlaceCursorAtEnd(current.purpose)
        notes.setTextAndPlaceCursorAtEnd(current.notes)
    }
    val purposeText = purpose.text.toString().trim()
    val notesText = notes.text.toString().trim()
    val tooLong = purposeText.length > RoomContext.MAX_PURPOSE_CHARS || notesText.encodeToByteArray().size > RoomContext.MAX_NOTES_BYTES
    val leadId = lead.takeIf { routing == RoomRouting.LEAD && it.isNotBlank() }
    val changes = roomSettingsChanges(current, purposeText, notesText, routing, leadId, room.room.members)
    val ready = changes.isNotEmpty() && !tooLong && (routing != RoomRouting.LEAD || leadId != null) && !room.extras.saving
    if (confirming) {
        Dialog(
            visible = true,
            onDismissRequest = { confirming = false },
            title = stringResource(Res.string.roomsbots_settings_confirm_title),
            message = changes.map { roomSettingsChangeText(it) }.joinToString("\n") + "\n\n" + stringResource(Res.string.roomsbots_settings_confirm_detail),
            actions = {
                Button(stringResource(Res.string.roomsbots_back), onClick = { confirming = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.roomsbots_save_to_gateway), onClick = { onSave(purposeText, notesText, routing, leadId) }, variant = ButtonVariant.Primary, size = ButtonSize.Small)
            },
        )
        return
    }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.roomsbots_settings_title),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.roomsbots_save), onClick = { confirming = true }, variant = ButtonVariant.Primary, size = ButtonSize.Small, enabled = ready)
        },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScrollWithBar(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(
                state = purpose,
                label = stringResource(Res.string.roomsbots_purpose),
                placeholder = stringResource(Res.string.roomsbots_purpose_hint),
                singleLine = false,
                maxLines = 3,
                supportingText = "${purposeText.length} / ${RoomContext.MAX_PURPOSE_CHARS}",
                error = stringResource(Res.string.roomsbots_too_long).takeIf { purposeText.length > RoomContext.MAX_PURPOSE_CHARS },
            )
            val noteBytes = notesText.encodeToByteArray().size
            TextField(
                state = notes,
                label = stringResource(Res.string.roomsbots_notes),
                placeholder = stringResource(Res.string.roomsbots_notes_hint),
                singleLine = false,
                maxLines = 8,
                supportingText = "$noteBytes / ${RoomContext.MAX_NOTES_BYTES}",
                error = stringResource(Res.string.roomsbots_too_long).takeIf { noteBytes > RoomContext.MAX_NOTES_BYTES },
            )
            SectionLabel(stringResource(Res.string.roomsbots_routing))
            room.extras.routingModes.forEach { mode ->
                ChoiceRow(routingLabel(mode), routingDetail(mode), selected = routing == mode) { routing = mode }
            }
            if (routing == RoomRouting.LEAD) {
                SectionLabel(stringResource(Res.string.roomsbots_lead))
                room.room.members.filter { it.memberId != null }.forEach { member ->
                    ChoiceRow(member.label, null, selected = lead == member.memberId) { lead = member.memberId.orEmpty() }
                }
            }
        }
    }
}

/** One setting the room's Save changes. */
internal sealed interface RoomSettingsChange {
    data object Purpose : RoomSettingsChange
    data object Notes : RoomSettingsChange
    data class Routing(val routing: String, val lead: String?) : RoomSettingsChange
}

/** What saving [purpose], [notes], [routing] and [leadId] changes against [current]. */
internal fun roomSettingsChanges(current: RoomContext, purpose: String, notes: String, routing: String, leadId: String?, members: List<RoomMember>): List<RoomSettingsChange> =
    buildList {
        if (purpose != current.purpose.trim()) add(RoomSettingsChange.Purpose)
        if (notes != current.notes.trim()) add(RoomSettingsChange.Notes)
        val leadChanged = routing == RoomRouting.LEAD && leadId != current.leadMemberId
        if (routing != current.routing || leadChanged) {
            add(RoomSettingsChange.Routing(routing, leadId?.let { id -> members.firstOrNull { it.memberId == id }?.label ?: id }))
        }
    }

@Composable
private fun roomSettingsChangeText(change: RoomSettingsChange): String = when (change) {
    RoomSettingsChange.Purpose -> stringResource(Res.string.roomsbots_change_purpose)
    RoomSettingsChange.Notes -> stringResource(Res.string.roomsbots_change_notes)
    is RoomSettingsChange.Routing -> stringResource(Res.string.roomsbots_change_routing, routingLabel(change.routing) + (change.lead?.let { " ($it)" } ?: ""))
}

@Composable
private fun routingLabel(mode: String): String = when (mode) {
    RoomRouting.LEAD -> stringResource(Res.string.roomsbots_routing_lead)
    RoomRouting.AUTO -> stringResource(Res.string.roomsbots_routing_auto)
    RoomRouting.EVERYONE -> stringResource(Res.string.roomsbots_routing_everyone)
    else -> mode
}

@Composable
private fun routingDetail(mode: String): String? = when (mode) {
    RoomRouting.LEAD -> stringResource(Res.string.roomsbots_routing_lead_detail)
    RoomRouting.AUTO -> stringResource(Res.string.roomsbots_routing_auto_detail)
    RoomRouting.EVERYONE -> stringResource(Res.string.roomsbots_routing_everyone_detail)
    else -> null
}

/** Which bots are in the room (2 to 6); Save first says who comes in and who goes, then sends it. */
@Composable
private fun RoomMembersDialog(room: OpenRoom, bots: List<Bot>, onDismiss: () -> Unit, onSave: (List<Bot>) -> Unit) {
    val members = room.room.members
    val selected = remember(room.room.roomId, members) {
        members.mapNotNull { it.profile ?: it.memberId }.toMutableStateList()
    }
    var confirming by remember { mutableStateOf(false) }
    // A member whose bot this gateway no longer lists still shows, so it can be kept or let go.
    val choices = remember(bots, members) {
        bots + members.mapNotNull { member -> (member.profile ?: member.memberId)?.takeIf { p -> bots.none { it.name == p } }?.let { Bot(name = it, displayName = member.label) } }
    }
    val picked = choices.filter { it.name in selected }
    val edit = roomMemberEdit(members, picked.map { it.name to it.label })
    val ready = edit.changes && picked.size in ROOM_MEMBER_RANGE && !room.extras.saving
    if (confirming) {
        Dialog(
            visible = true,
            onDismissRequest = { confirming = false },
            title = stringResource(Res.string.roomsbots_members_confirm_title),
            message = listOfNotNull(
                edit.added.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.roomsbots_members_adding, it.joinToString(", ")) },
                edit.removed.takeIf { it.isNotEmpty() }?.let { stringResource(Res.string.roomsbots_members_removing, it.joinToString(", ")) },
                stringResource(Res.string.roomsbots_members_confirm_detail),
            ).joinToString("\n\n"),
            actions = {
                Button(stringResource(Res.string.roomsbots_back), onClick = { confirming = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.roomsbots_save_to_gateway), onClick = { onSave(picked) }, variant = ButtonVariant.Primary, size = ButtonSize.Small)
            },
        )
        return
    }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.roomsbots_members_title),
        message = stringResource(Res.string.roomsbots_members_detail, ROOM_MEMBER_RANGE.first, ROOM_MEMBER_RANGE.last),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.roomsbots_save), onClick = { confirming = true }, variant = ButtonVariant.Primary, size = ButtonSize.Small, enabled = ready)
        },
    ) {
        Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScrollWithBar()) {
            choices.forEach { bot ->
                val on = bot.name in selected
                val full = !on && selected.size >= ROOM_MEMBER_RANGE.last
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget)
                        .clip(RoundedCornerShape(Theme[radii][radiusMedium]))
                        .background(if (on) Theme[colors][accentSoft] else Color.Transparent)
                        .handCursor(!full)
                        .toggleable(value = on, enabled = !full, role = Role.Checkbox) { if (on) selected.remove(bot.name) else selected.add(bot.name) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotAvatar(bot, null, size = 28.dp)
                    Text(
                        bot.label,
                        style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
                        color = Theme[colors][if (full) textTertiary else text],
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(on)
                }
            }
        }
    }
}

/** The room's max bot rounds, with what each one costs. Kept on this device; nothing goes to the gateway. */
@Composable
private fun RoomRoundsDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var picked by remember { mutableStateOf(current) }
    Dialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.roomsbots_rounds_title),
        message = stringResource(Res.string.roomsbots_rounds_detail, ROOM_MAX_BOT_MESSAGES_PER_SEND),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.roomsbots_save), onClick = { onPick(picked) }, variant = ButtonVariant.Primary, size = ButtonSize.Small, enabled = picked != current)
        },
    ) {
        ROOM_BOT_ROUNDS_CHOICES.forEach { rounds ->
            ChoiceRow(
                if (rounds <= ROOM_BOT_ROUNDS_OFF) stringResource(Res.string.roomsbots_rounds_off) else stringResource(Res.string.roomsbots_rounds_up_to, rounds),
                if (rounds <= ROOM_BOT_ROUNDS_OFF) stringResource(Res.string.roomsbots_rounds_off_detail)
                else stringResource(Res.string.roomsbots_rounds_cost, rounds - 1),
                selected = picked == rounds,
            ) { picked = rounds }
        }
    }
}

/** A radio-like row: [title], an optional [detail] under it, picked when [selected]. */
@Composable
private fun ChoiceRow(title: String, detail: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .clip(RoundedCornerShape(Theme[radii][radiusMedium]))
            .background(if (selected) Theme[colors][accentSoft] else Color.Transparent)
            .handCursor()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
            detail?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textSecondary]) }
        }
        Switch(selected)
    }
}

/**
 * Above the composer: Continue when the discussion stopped at its round limit, and where the bot rounds stand
 * while a chain of follow-ups runs (with Stop beside the composer as always).
 */
@Composable
internal fun RoomRoundsBar(room: OpenRoom, actions: RoomsBotsActions?) {
    val extras = room.extras
    val paused = extras.pausedDiscussion.takeIf { actions != null && !room.working }
    val chained = extras.maxRounds > ROOM_BOT_ROUNDS_OFF && extras.round > 1
    if (paused == null && !chained) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (chained) {
            Text(
                stringResource(Res.string.roomsbots_round_of, extras.round.coerceAtMost(extras.maxRounds), extras.maxRounds),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        if (paused != null && actions != null) {
            Surface(Modifier.fillMaxWidth(), elevated = true) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.roomsbots_continue_detail),
                        style = Theme[typography][bodySmall],
                        color = Theme[colors][textSecondary],
                        modifier = Modifier.weight(1f),
                    )
                    Button(stringResource(Res.string.roomsbots_continue), onClick = actions::continueDiscussion, variant = ButtonVariant.Primary, size = ButtonSize.Small)
                }
            }
        }
    }
}

/** Discard beside Retry, for a failed turn the gateway lets go of. */
@Composable
internal fun RoomDiscardButton(room: OpenRoom, action: RoomPendingAction, onAsk: (RoomsBotsAsk) -> Unit) {
    if (!room.extras.discardSupported) return
    val discard = room.pendingActions.firstOrNull { it.kind == DISCARD && it.taskId == action.taskId } ?: action.takeIf { it.kind == DISCARD } ?: return
    Button(stringResource(Res.string.roomsbots_discard), onClick = { onAsk(RoomsBotsAsk.Discard(discard)) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
}

/** The waiting actions the room's list draws: a Discard row rides with its Retry, unless it stands alone. */
internal fun roomShownActions(actions: List<RoomPendingAction>): List<RoomPendingAction> =
    actions.filter { it.kind != DISCARD || actions.none { other -> other.kind != DISCARD && other.taskId == it.taskId } }

private const val DISCARD = "discard"

/** The files of the user's [line], each with Open and Save, read whole from the room when tapped. */
@Composable
internal fun RoomAttachmentDownloads(line: RoomLine.Message) {
    val local = LocalRoomsBots.current ?: return
    if (!local.extras.downloadSupported || line.attachments.isEmpty()) return
    val media = rememberMediaActions()
    val notify = LocalRoomMedia.current?.notify ?: {}
    val scope = rememberCoroutineScope()
    var loading by remember(line.eventId) { mutableStateOf<String?>(null) }
    val failed = stringResource(Res.string.roomsbots_download_failed)
    fun fetch(file: RoomAttachment, then: suspend (ByteArray, String) -> Unit) {
        if (loading != null) return
        loading = file.attachmentId
        scope.launch {
            try {
                local.actions.download(line.eventId, file)
                    .onSuccess { then(it.bytes, it.name) }
                    .onFailure { notify(it.message?.let { why -> "$failed $why" } ?: failed) }
            } finally {
                loading = null
            }
        }
    }
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        line.attachments.forEach { file ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(file.name, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (loading == file.attachmentId) Spinner(Modifier.size(14.dp))
                IconButton(Lucide.ExternalLink, contentDescription = stringResource(Res.string.roomsbots_open_file, file.name), onClick = {
                    fetch(file) { bytes, name -> media.open(bytes, name)?.let(notify) }
                })
                IconButton(Lucide.Download, contentDescription = stringResource(Res.string.roomsbots_save_file, file.name), onClick = {
                    fetch(file) { bytes, name -> media.saveOutcome(bytes, name)?.let { notify(it.text) } }
                })
            }
        }
    }
}

/** [note] in the app's language; names and the gateway's reasons stay as written. */
@Composable
internal fun roomsBotsNoteText(note: RoomsBotsNote): String = when (note) {
    is RoomsBotsNote.AutoFollowUp -> stringResource(Res.string.roomsbots_note_follow_up, note.summary)
    is RoomsBotsNote.MembersChanged -> when {
        note.added.isNotEmpty() && note.removed.isNotEmpty() ->
            stringResource(Res.string.roomsbots_note_members_both, note.added.joinToString(", "), note.removed.joinToString(", "))
        note.added.isNotEmpty() -> stringResource(Res.string.roomsbots_note_members_added, note.added.joinToString(", "))
        note.removed.isNotEmpty() -> stringResource(Res.string.roomsbots_note_members_removed, note.removed.joinToString(", "))
        else -> stringResource(Res.string.roomsbots_note_members_changed)
    }
    is RoomsBotsNote.MemberUnavailable -> stringResource(
        Res.string.roomsbots_note_unavailable,
        note.member ?: stringResource(Res.string.rooms_note_member),
        note.error ?: stringResource(Res.string.rooms_note_unknown_error),
    )
    is RoomsBotsNote.SettingsChanged -> stringResource(Res.string.roomsbots_note_settings, routingLabel(note.routing) + (note.lead?.let { " ($it)" } ?: ""))
    RoomsBotsNote.RoundLimit -> stringResource(Res.string.roomsbots_note_round_limit)
    RoomsBotsNote.Continued -> stringResource(Res.string.roomsbots_note_continued)
    is RoomsBotsNote.Routed -> if (note.members.isEmpty()) stringResource(Res.string.roomsbots_note_routed_everyone)
    else stringResource(Res.string.roomsbots_note_routed, note.members.joinToString(", "))
}
