package dev.hermeskotlin.ui.chatlist4

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Server
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.UsersRound
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chatlist4.CrossRoom
import dev.hermeskotlin.core.chatlist4.CrossRoomEntry
import dev.hermeskotlin.core.chatlist4.CrossRoomMember
import dev.hermeskotlin.core.chatlist4.CrossRoomProgress
import dev.hermeskotlin.core.chatlist4.CrossRoomSender
import dev.hermeskotlin.core.chatlist4.CrossRoomStore
import dev.hermeskotlin.core.rooms.RoomLine
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.bots.LocalBotFaces
import dev.hermeskotlin.ui.chat.BarButton
import dev.hermeskotlin.ui.chat.BarStatus
import dev.hermeskotlin.ui.chat.StatusTone
import dev.hermeskotlin.ui.chat.TopBar
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.rooms.MemberLine
import dev.hermeskotlin.ui.rooms.UserLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The rooms made on this device with bots on several gateways (chatlist4): which one is open, and which members each
 * is waiting on. A send runs in the app's scope, so leaving the room doesn't drop a reply on its way.
 */
object CrossRooms {
    private val _open = MutableStateFlow<String?>(null)

    /** The room on screen in the chat's place; null for none. */
    val open: StateFlow<String?> = _open.asStateFlow()

    private val _waiting = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    /** By room id, the members whose reply is on its way. */
    val waiting: StateFlow<Map<String, Set<String>>> = _waiting.asStateFlow()

    fun open(id: String) {
        _open.value = id
    }

    fun close() {
        _open.value = null
    }

    internal fun send(roomId: String, text: String) {
        val sender = koinOrNull<CrossRoomSender>() ?: return
        val scope = koinOrNull<CoroutineScope>() ?: return
        scope.launch {
            sender.send(roomId, text) { progress ->
                _waiting.update { all ->
                    val now = all[roomId].orEmpty()
                    val next = when (progress) {
                        is CrossRoomProgress.Waiting -> now + progress.memberKey
                        is CrossRoomProgress.Done -> now - progress.memberKey
                    }
                    if (next.isEmpty()) all - roomId else all + (roomId to next)
                }
            }
        }
    }
}

private inline fun <reified T : Any> koinOrNull(): T? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull()

internal fun crossRoomStoreOrNull(): CrossRoomStore? = koinOrNull()

/** The rooms made on this device, read once; empty without the store (previews, tests). */
@Composable
internal fun rememberCrossRooms(): List<CrossRoom> {
    val store = remember { crossRoomStoreOrNull() } ?: return emptyList()
    LaunchedEffect(store) { store.load() }
    val rooms by store.rooms.collectAsState()
    return rooms
}

/** "Scribe (Mac), Ops (Box)": who is in the room and where. */
internal fun crossRoomSubtitle(room: CrossRoom): String = room.members.joinToString(", ") { "${it.label} (${it.gatewayLabel})" }

/**
 * The roster's \"Rooms across gateways\" section: the rooms made here, and + to make one. Shown once there is one,
 * or once another gateway is signed in ([canMake]).
 */
internal fun LazyListScope.crossRoomSection(rooms: List<CrossRoom>, canMake: Boolean, onOpen: (CrossRoom) -> Unit, onNew: () -> Unit, onDelete: (CrossRoom) -> Unit) {
    if (rooms.isEmpty() && !canMake) return
    item(key = "chatlist4-crossrooms") {
        Row(Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).padding(start = 12.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.port4_chatlist4_rooms_section), style = Theme[typography][label], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
            if (canMake) IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.port4_chatlist4_rooms_new), onClick = onNew, tint = Theme[colors][textTertiary])
        }
    }
    if (rooms.isEmpty()) {
        item(key = "chatlist4-crossrooms-empty") {
            Text(
                stringResource(Res.string.port4_chatlist4_rooms_none),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            )
        }
    }
    items(rooms, key = { "chatlist4-crossroom:${it.id}" }) { room -> CrossRoomRow(room, { onOpen(room) }, { onDelete(room) }) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CrossRoomRow(room: CrossRoom, onClick: () -> Unit, onDelete: () -> Unit) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    var asking by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .heightIn(min = 60.dp)
            .glass(shape)
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onClickLabel = stringResource(Res.string.port4_chatlist4_rooms_open, room.name),
                onLongClick = { asking = true },
                onLongClickLabel = stringResource(Res.string.port4_chatlist4_rooms_delete),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // In a box the size of a bot's face, so the names line up with the bots' above.
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            UnstyledIcon(Lucide.UsersRound, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(room.name, style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(crossRoomSubtitle(room), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Dialog(
        visible = asking,
        onDismissRequest = { asking = false },
        title = stringResource(Res.string.port4_chatlist4_rooms_delete_title, room.name),
        message = stringResource(Res.string.port4_chatlist4_rooms_delete_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { asking = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.port4_chatlist4_rooms_delete), onClick = { asking = false; onDelete() }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

/**
 * Name a room and pick its bots, from any of the signed-in gateways; two at least. Each gateway is a header with the
 * gateway icon, its bots chips that show a tick once picked, and the action counts them ("Make room · 2").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CreateCrossRoomDialog(
    visible: Boolean,
    candidates: List<CrossRoomMember>,
    onDismiss: () -> Unit,
    onCreate: (String, List<CrossRoomMember>) -> Unit,
    /** The bots ticked when it opens (snapshots); none in the app. */
    initialPicked: Set<String> = emptySet(),
) {
    val name = rememberTextFieldState()
    var picked by remember { mutableStateOf(initialPicked) }
    LaunchedEffect(visible) {
        if (visible) {
            picked = initialPicked
            name.clearText()
        }
    }
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.port4_chatlist4_rooms_new),
        message = stringResource(Res.string.port4_chatnav4_room_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(
                if (picked.isEmpty()) stringResource(Res.string.port4_chatlist4_rooms_create)
                else stringResource(Res.string.port4_chatnav4_room_make_count, picked.size),
                enabled = picked.size >= 2,
                size = ButtonSize.Small,
                onClick = { onCreate(name.text.toString(), candidates.filter { it.key in picked }) },
            )
        },
    ) {
        // Scrolls on a short screen (the Flip's cover), so the actions below always show.
        Column(Modifier.weight(1f, fill = false).verticalScrollWithBar(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(state = name, label = stringResource(Res.string.port4_chatlist4_rooms_name), placeholder = stringResource(Res.string.port4_chatlist4_rooms_name_hint))
            // What to do, right over the chips: in the accent until two are picked.
            Text(
                stringResource(Res.string.port4_chatnav4_room_pick),
                style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold),
                color = Theme[colors][if (picked.size >= 2) textTertiary else accentText],
                maxLines = 1,
                modifier = Modifier.padding(top = 4.dp),
            )
            for ((gatewayLabel, bots) in candidates.groupBy { it.gatewayLabel }) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.padding(top = 2.dp).semantics(mergeDescendants = true) { heading() },
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UnstyledIcon(Lucide.Server, contentDescription = null, tint = Theme[colors][textSecondary], modifier = Modifier.size(16.dp))
                        Text(gatewayLabel, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        bots.forEach { member ->
                            CrossRoomPickChip(member.label, selected = member.key in picked, onClick = {
                                picked = if (member.key in picked) picked - member.key else picked + member.key
                            })
                        }
                    }
                }
            }
        }
    }
}

/**
 * A bot to pick for a room: the filter chips' pill and their selected look (the accent's tint, edge and text), with a
 * tick before the name once picked, so the choice shows without comparing colours.
 */
@Composable
private fun CrossRoomPickChip(name: String, selected: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    val ink = if (selected) Theme[colors][accentText] else Theme[colors][text]
    val interaction = remember { MutableInteractionSource() }
    val pickedWords = stringResource(Res.string.port4_chatnav4_room_picked)
    Box(
        Modifier
            .heightIn(min = MinTouchTarget)
            .handCursor()
            .toggleable(selected, interaction, indication = null, role = Role.Checkbox, onValueChange = { onClick() })
            .semantics { if (selected) stateDescription = pickedWords },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = 34.dp)
                .clip(shape)
                .border(1.dp, if (selected) Theme[colors][accentStroke] else Theme[colors][strokeStrong], shape)
                .background(Theme[colors][if (selected) accentSoft else surface2], shape)
                .indication(interaction, rememberHoverIndication(ink, shape))
                .padding(start = if (selected) 10.dp else 14.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) UnstyledIcon(Lucide.Check, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
            Text(name, style = Theme[typography][label].copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium), color = ink, singleLine = true)
        }
    }
}

/**
 * A room made here, in the chat's place: its transcript (each bot under its name and gateway) and a composer whose
 * message goes to the room's members only, each on its own gateway.
 */
@Composable
fun CrossRoomScreen(roomId: String, onOpenSidebar: () -> Unit, onBack: () -> Unit) {
    val rooms = rememberCrossRooms()
    val room = rooms.firstOrNull { it.id == roomId }
    PlatformBackHandler(enabled = true, onBack = onBack)
    if (room == null) {
        // Deleted meanwhile (or not loaded yet): nothing to show.
        Box(Modifier.fillMaxSize())
        return
    }
    val waitingAll by CrossRooms.waiting.collectAsState()
    CrossRoomView(room, waitingAll[room.id].orEmpty(), onOpenSidebar, onBack, onSend = { CrossRooms.send(room.id, it) })
}

/** The room as drawn, from plain data (snapshots draw this). */
@Composable
internal fun CrossRoomView(room: CrossRoom, waiting: Set<String>, onOpenSidebar: () -> Unit, onBack: () -> Unit, onSend: (String) -> Unit) {
    val faces = LocalBotFaces.current
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        contentAlignment = Alignment.TopCenter,
    ) {
        // A short screen (the Flip's cover) keeps its height for the lines: no member line or footnote there.
        val short = maxHeight < SHORT_ROOM
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
            TopBar(
                title = room.name,
                titleFace = null,
                status = BarStatus(stringResource(Res.string.port4_chatlist4_rooms_status, room.members.size), if (waiting.isEmpty()) StatusTone.Neutral else StatusTone.Busy),
                onOpenSidebar = onOpenSidebar,
                onNewChat = null,
                onOpenMenu = null,
                trailing = { BarButton(Lucide.X, stringResource(Res.string.rooms_close), onClick = onBack) },
            )
            if (!short) Text(
                crossRoomSubtitle(room),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (room.entries.isEmpty()) {
                    Text(
                        stringResource(Res.string.port4_chatlist4_rooms_empty),
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        style = Theme[typography][caption],
                        color = Theme[colors][textTertiary],
                        textAlign = TextAlign.Center,
                    )
                } else {
                    val list = rememberLazyListState()
                    LaunchedEffect(room.entries.size) { list.animateScrollToItem(room.entries.size - 1) }
                    LazyColumn(
                        state = list,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(room.entries, key = { _, e -> e.id }) { index, entry ->
                            val line = entry.toRoomLine(index)
                            when {
                                entry.fromUser -> UserLine(line)
                                entry.failed -> Text(
                                    stringResource(Res.string.port4_chatlist4_rooms_member_failed, "${entry.name} (${entry.gatewayLabel})", entry.text),
                                    style = Theme[typography][caption],
                                    color = Theme[colors][warning],
                                )
                                else -> {
                                    val previous = room.entries.getOrNull(index - 1)
                                    MemberLine(line, continued = previous != null && !previous.failed && previous.memberKey == entry.memberKey, faces = faces)
                                }
                            }
                        }
                    }
                }
            }
            CrossRoomComposer(room, waiting, onSend, footnote = !short)
        }
    }
}

/** A transcript line as the hosted room draws it: the bot named with its gateway, its face by its profile. */
private fun CrossRoomEntry.toRoomLine(index: Int) = RoomLine.Message(
    seq = index,
    fromUser = fromUser,
    speaker = if (fromUser) null else "$name \u00B7 $gatewayLabel",
    text = text,
    eventId = id,
    profile = memberKey?.substringAfterLast('|').takeUnless { fromUser },
    createdAt = at / 1000.0,
)

@Composable
private fun CrossRoomComposer(room: CrossRoom, waiting: Set<String>, onSend: (String) -> Unit, footnote: Boolean) {
    val prompt = rememberTextFieldState()
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (waiting.isNotEmpty()) {
            val names = room.members.filter { it.key in waiting }.joinToString(", ") { it.label }
            Text(stringResource(Res.string.port4_chatlist4_rooms_waiting, names), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(state = prompt, modifier = Modifier.weight(1f), placeholder = stringResource(Res.string.port4_chatlist4_rooms_hint), singleLine = false, maxLines = 5)
            Button(
                stringResource(Res.string.port4_chatlist4_rooms_send),
                enabled = prompt.text.isNotBlank() && waiting.isEmpty(),
                size = ButtonSize.Small,
                onClick = {
                    onSend(prompt.text.toString())
                    prompt.clearText()
                },
            )
        }
        if (footnote) Text(stringResource(Res.string.port4_chatlist4_rooms_cost, room.members.size), style = Theme[typography][caption], color = Theme[colors][textTertiary])
    }
}

/** Below this height a room drops its member line and footnote. */
private val SHORT_ROOM = 480.dp
