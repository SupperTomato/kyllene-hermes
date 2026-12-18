package dev.hermeskotlin.ui.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Sun
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Badge
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.DockItem
import dev.hermeskotlin.designsystem.components.FloatingDock
import dev.hermeskotlin.designsystem.components.FloatingDockBottomGap
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.TintedIconSize
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.home.LunaUnreadDot
import dev.hermeskotlin.ui.home.lunaNight
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** The places on the floating dock besides Talk and Menu. */
enum class LunaDockPlace { Chats, Inbox, Today }

/**
 * The phone's floating dock (designsystem FloatingDock), wired: Chats (Home), Inbox with its unread dot, Talk in the
 * middle, Today, and Menu. [place] is the one showing; null marks none.
 */
@Composable
fun LunaHomeDock(
    place: LunaDockPlace?,
    inboxUnread: Boolean,
    onPlace: (LunaDockPlace) -> Unit,
    onTalk: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inboxWords = stringResource(if (inboxUnread) Res.string.luna_shell_dock_inbox_unread else Res.string.luna_shell_dock_inbox)
    val dockWords = stringResource(Res.string.luna_shell_dock)
    val items = listOf(
        DockItem(Lucide.MessageCircle, stringResource(Res.string.luna_shell_dock_chats), place == LunaDockPlace.Chats, { onPlace(LunaDockPlace.Chats) }),
        DockItem(Lucide.Inbox, inboxWords, place == LunaDockPlace.Inbox, { onPlace(LunaDockPlace.Inbox) }, unread = inboxUnread),
        DockItem(Lucide.Sun, stringResource(Res.string.luna_shell_dock_today), place == LunaDockPlace.Today, { onPlace(LunaDockPlace.Today) }),
        DockItem(Lucide.LayoutGrid, stringResource(Res.string.luna_shell_dock_menu), false, onMenu),
    )
    val ground = Theme[colors][background]
    Box(
        modifier
            .fillMaxWidth()
            // What scrolls under the dock fades into the ground, so no row reads through it.
            .drawBehind { drawRect(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.58f to ground)) }
            .padding(top = 36.dp, bottom = FloatingDockBottomGap),
        contentAlignment = Alignment.BottomCenter,
    ) {
        FloatingDock(
            items = items,
            onTalk = onTalk,
            talkLabel = stringResource(Res.string.luna_shell_dock_talk),
            talkAt = 2,
            modifier = Modifier.semantics { contentDescription = dockWords },
        )
    }
}

/** The room a list keeps at its end so its last rows scroll out from under the dock. */
val LunaDockReserve: Dp = 104.dp

/**
 * The Menu sheet (mockup Menu): the wordmark with the gateway and profile in use ([where], its dot green while
 * [connected]; a tap opens the account sheet), a search over chats, pages and settings, then the pages as tiles in
 * tinted circles, the main places first and Hermes's after, and Edit this menu at the foot.
 */
@Composable
fun LunaMenuSheet(
    visible: Boolean,
    tiles: List<LunaDestination>,
    where: String,
    connected: Boolean?,
    inboxUnread: Int,
    onPick: (LunaDestination) -> Unit,
    onAccount: () -> Unit,
    onSearch: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    BottomSheet(visible = visible, onDismiss = onDismiss, fromBottom = true) {
        LunaMenuContent(
            tiles, where, connected, inboxUnread,
            onPick = { onDismiss(); onPick(it) }, onAccount = { onDismiss(); onAccount() }, onSearch = { onDismiss(); onSearch() }, onEdit = { onDismiss(); onEdit() },
        )
    }
}

/** The Menu sheet's inside, apart from the sheet, for previews. */
@Composable
fun LunaMenuContent(
    tiles: List<LunaDestination>,
    where: String,
    connected: Boolean?,
    inboxUnread: Int,
    onPick: (LunaDestination) -> Unit,
    onAccount: () -> Unit,
    onSearch: () -> Unit,
    onEdit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(lunaCrescent(lunaNight()), contentDescription = null, modifier = Modifier.size(30.dp))
            Spacer(Modifier.size(9.dp))
            Text(
                stringResource(Res.string.luna_shell_wordmark),
                style = Theme[typography][wordmark],
                color = Theme[colors][text],
                singleLine = true,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            LunaWherePill(where, connected, onAccount)
        }
        LunaSearchRow(stringResource(Res.string.luna_shell_menu_search), onSearch)
        val main = tiles.filter { it.group == LunaMenuGroup.Main }
        val hermes = tiles.filter { it.group == LunaMenuGroup.Hermes }
        val settings = tiles.filter { it == LunaDestination.Settings }
        LunaTileGrid(main, inboxUnread, onPick)
        if (hermes.isNotEmpty()) {
            Text(
                stringResource(Res.string.luna_shell_group_hermes),
                style = Theme[typography][label],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
            )
        }
        LunaTileGrid(hermes + settings, inboxUnread, onPick)
        Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.Center) {
            Button(
                stringResource(Res.string.luna_shell_edit_menu), onClick = onEdit,
                variant = ButtonVariant.Ghost, size = ButtonSize.Small, leadingIcon = Lucide.ListOrdered,
            )
        }
    }
}

/** The gateway and profile in use, as a small glass pill with the connection's dot (the mockup's `.gw`). */
@Composable
private fun LunaWherePill(where: String, connected: Boolean?, onClick: () -> Unit) {
    val dot = when (connected) {
        true -> Theme[colors][success]
        false -> Theme[colors][warning]
        null -> Theme[colors][textTertiary]
    }
    val spoken = stringResource(Res.string.luna_shell_menu_account, where)
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .heightIn(min = 32.dp)
                .widthIn(max = 180.dp)
                .background(Theme[colors][surface2], CircleShape)
                .border(1.dp, Theme[colors][stroke], CircleShape)
                .padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).background(dot, CircleShape))
            Text(where, style = Theme[typography][caption], color = Theme[colors][textSecondary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(15.dp))
        }
    }
}

/** A field-like row that opens the search (the mockup's `.search`). */
@Composable
private fun LunaSearchRow(words: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .padding(bottom = 18.dp)
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(Theme[colors][surface2], shape)
            .border(1.dp, Theme[colors][stroke], shape)
            .handCursor()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.Search, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(19.dp))
        Text(words, style = Theme[typography][body], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** [tiles] four to a row (the mockup's `.grid`), each a 56dp tinted circle over its name. */
@Composable
private fun LunaTileGrid(tiles: List<LunaDestination>, inboxUnread: Int, onPick: (LunaDestination) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (row in tiles.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (tile in row) {
                    LunaTile(tile, badge = inboxUnread.takeIf { tile == LunaDestination.Inbox } ?: 0, onClick = { onPick(tile) }, modifier = Modifier.weight(1f))
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LunaTile(tile: LunaDestination, badge: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val name = stringResource(tile.label)
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .handCursor()
            .clickable(role = Role.Button, onClickLabel = name, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            TintedIcon(tile.icon, tile.tint(), size = TintedIconSize.Tile, glow = true)
            if (badge > 0) Badge(badge, Modifier.align(Alignment.TopEnd))
        }
        Text(
            name,
            style = Theme[typography][caption].copy(fontSize = 12.sp, lineHeight = 15.sp),
            color = Theme[colors][text],
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Edit this menu: the pages on the menu in their order, each moved up or down within its group or hidden, then the
 * hidden ones to show again; Reset puts it back as it came. Every change is saved at once ([onUpdate]).
 */
@Composable
fun LunaMenuEditSheet(visible: Boolean, settings: AppSettings?, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onDismiss: () -> Unit) {
    BottomSheet(visible = visible, onDismiss = onDismiss, fromBottom = true) {
        LunaMenuEditContent(settings, onUpdate, onDone = onDismiss)
    }
}

/** Edit this menu's inside, apart from the sheet, for previews. */
@Composable
fun LunaMenuEditContent(settings: AppSettings?, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onDone: () -> Unit) {
    val order = lunaMenuOrder(settings?.lunaMenuOrder.orEmpty())
    val hidden = settings?.let { s -> order.filter { lunaMenuHides(it, s.lunaMenuHidden, s.sidebarNavHidden) } }.orEmpty()
    val shown = order - hidden.toSet()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        SheetHeader(stringResource(Res.string.luna_shell_edit_menu), stringResource(Res.string.luna_shell_edit_note))
        LunaEditLabel(stringResource(Res.string.luna_shell_edit_shown))
        shown.forEach { dest ->
            val inGroup = shown.filter { it.group == dest.group }
            LunaEditRow(
                dest,
                onUp = { onUpdate { it.copy(lunaMenuOrder = lunaMenuMoved(it.lunaMenuOrder, dest, up = true)) } }.takeIf { inGroup.first() != dest },
                onDown = { onUpdate { it.copy(lunaMenuOrder = lunaMenuMoved(it.lunaMenuOrder, dest, up = false)) } }.takeIf { inGroup.last() != dest },
                onToggle = { onUpdate { it.withLunaMenuShown(dest, shown = false) } }.takeIf { dest.hideable },
                hiddenNow = false,
            )
        }
        LunaEditLabel(stringResource(Res.string.luna_shell_edit_hidden))
        if (hidden.isEmpty()) {
            Text(
                stringResource(Res.string.luna_shell_edit_none_hidden),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
        hidden.forEach { dest ->
            LunaEditRow(dest, onUp = null, onDown = null, onToggle = { onUpdate { it.withLunaMenuShown(dest, shown = true) } }, hiddenNow = true)
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(stringResource(Res.string.luna_shell_edit_reset), onClick = { onUpdate { it.withLunaMenuReset() } }, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.luna_shell_edit_done), onClick = onDone)
        }
    }
}

@Composable
private fun LunaEditLabel(words: String) {
    Text(
        words,
        style = Theme[typography][label],
        color = Theme[colors][textTertiary],
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun LunaEditRow(dest: LunaDestination, onUp: (() -> Unit)?, onDown: (() -> Unit)?, onToggle: (() -> Unit)?, hiddenNow: Boolean) {
    val name = stringResource(dest.label)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TintedIcon(dest.icon, dest.tint(), size = TintedIconSize.Small)
        Text(
            name,
            style = Theme[typography][body],
            color = Theme[colors][if (hiddenNow) textTertiary else text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!hiddenNow) {
            IconButton(Lucide.ArrowUp, stringResource(Res.string.luna_shell_edit_up, name), onClick = onUp ?: {}, enabled = onUp != null)
            IconButton(Lucide.ArrowDown, stringResource(Res.string.luna_shell_edit_down, name), onClick = onDown ?: {}, enabled = onDown != null)
        }
        if (onToggle != null) {
            IconButton(
                if (hiddenNow) Lucide.Eye else Lucide.EyeOff,
                stringResource(if (hiddenNow) Res.string.luna_shell_edit_show else Res.string.luna_shell_edit_hide, name),
                onClick = onToggle,
            )
        } else {
            // Settings stays: the room its button would take, and why.
            val keeps = stringResource(Res.string.luna_shell_edit_keeps_one)
            Spacer(Modifier.size(48.dp).semantics { contentDescription = keeps })
        }
    }
}

/**
 * The wide screens' docked sidebar's pages (nav glass, as the menu's tiles): each a row with its tinted icon, the
 * page showing beside the list marked; the Hermes group folds away under its label.
 */
@Composable
fun LunaNavRows(
    destinations: List<LunaDestination>,
    selected: LunaDestination?,
    inboxUnread: Int,
    onPick: (LunaDestination) -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = 40.dp,
) {
    var hermesFolded by rememberSaveable { mutableStateOf(false) }
    val (hermes, rest) = destinations.partition { it.group == LunaMenuGroup.Hermes }
    val main = rest.filter { it != LunaDestination.Settings }
    val settingsRow = rest.firstOrNull { it == LunaDestination.Settings }
    // At most a third of a short window: the chats keep the rest; the rows scroll within it.
    val most = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()
    } * 0.38f
    Column(modifier.fillMaxWidth().heightIn(max = most).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
        main.forEach { LunaNavRow(it, it == selected, inboxUnread.takeIf { n -> it == LunaDestination.Inbox && n > 0 } ?: 0, rowHeight) { onPick(it) } }
        if (hermes.isNotEmpty()) {
            val words = stringResource(Res.string.luna_shell_group_hermes)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .handCursor()
                    .clickable(role = Role.Button) { hermesFolded = !hermesFolded }
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
                    .semantics(mergeDescendants = true) { heading() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(words, style = Theme[typography][label], color = Theme[colors][textTertiary], modifier = Modifier.weight(1f))
                UnstyledIcon(Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp).rotate(if (hermesFolded) -90f else 0f))
            }
            if (!hermesFolded) hermes.forEach { LunaNavRow(it, it == selected, 0, rowHeight) { onPick(it) } }
        }
        settingsRow?.let { LunaNavRow(it, false, 0, rowHeight) { onPick(it) } }
    }
}

@Composable
private fun LunaNavRow(dest: LunaDestination, selected: Boolean, badge: Int, height: Dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(shape)
            .background(if (selected) Theme[colors][surface2] else Color.Transparent, shape)
            .handCursor()
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TintedIcon(dest.icon, dest.tint(), size = TintedIconSize.Small)
        Text(
            stringResource(dest.label),
            style = Theme[typography][body].copy(fontSize = 14.sp),
            color = Theme[colors][if (selected) accentText else text],
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (badge > 0) LunaUnreadDot()
    }
}
