package dev.hermeskotlin.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Braces
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.Feather
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Package
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Wrench
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.tintAmber
import dev.hermeskotlin.designsystem.tintLilac
import dev.hermeskotlin.designsystem.tintMint
import dev.hermeskotlin.designsystem.tintPeriwinkle
import dev.hermeskotlin.designsystem.tintRose
import dev.hermeskotlin.designsystem.tintSilver
import dev.hermeskotlin.designsystem.tintSky
import dev.hermeskotlin.ui.SidebarPage
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource

/** Where a [LunaDestination] sits in the menu: the everyday places, the Hermes group, then Settings on its own. */
enum class LunaMenuGroup { Main, Hermes, End }

/**
 * A place the menu sheet (phones) and the wide sidebar's page rows open. [pages] are the old sidebar pages it stands
 * for: hiding every one of them in Settings › Sidebar pages hides it too, and showing it again shows them.
 */
enum class LunaDestination(val group: LunaMenuGroup, val pages: List<SidebarPage>) {
    Today(LunaMenuGroup.Main, listOf(SidebarPage.Today)),
    Chats(LunaMenuGroup.Main, listOf(SidebarPage.Chats)),
    BotsRooms(LunaMenuGroup.Main, listOf(SidebarPage.Bots)),
    Inbox(LunaMenuGroup.Main, listOf(SidebarPage.Inbox)),
    Scheduled(LunaMenuGroup.Main, listOf(SidebarPage.Scheduled)),
    SkillsTools(LunaMenuGroup.Hermes, listOf(SidebarPage.Capabilities)),
    Plugins(LunaMenuGroup.Hermes, listOf(SidebarPage.Plugins)),
    Config(LunaMenuGroup.Hermes, listOf(SidebarPage.Config)),
    InsightsUsage(LunaMenuGroup.Hermes, listOf(SidebarPage.Insights, SidebarPage.SubscriptionUsage)),
    Magpie(LunaMenuGroup.Hermes, listOf(SidebarPage.Magpie)),
    Settings(LunaMenuGroup.End, emptyList()),
    ;

    /** Settings is always on the menu: every hidden page stays one step from it. */
    val hideable: Boolean get() = this != Settings

    companion object {
        /** The destination standing for an old sidebar [page] (Archived is Home's filter now: none). */
        fun of(page: SidebarPage): LunaDestination? = entries.firstOrNull { page in it.pages }
    }
}

/** The destination's icon, on its tile and its row. */
val LunaDestination.icon: ImageVector
    get() = when (this) {
        LunaDestination.Today -> Lucide.Sun
        LunaDestination.Chats -> Lucide.MessagesSquare
        LunaDestination.BotsRooms -> Lucide.Users
        LunaDestination.Inbox -> Lucide.Inbox
        LunaDestination.Scheduled -> Lucide.CalendarClock
        LunaDestination.SkillsTools -> Lucide.Wrench
        LunaDestination.Plugins -> Lucide.Package
        LunaDestination.Config -> Lucide.Braces
        LunaDestination.InsightsUsage -> Lucide.ChartColumn
        LunaDestination.Magpie -> Lucide.Feather
        LunaDestination.Settings -> Lucide.SlidersHorizontal
    }

/** The destination's name. */
val LunaDestination.label: StringResource
    get() = when (this) {
        LunaDestination.Today -> Res.string.luna_shell_dest_today
        LunaDestination.Chats -> Res.string.luna_shell_dest_chats
        LunaDestination.BotsRooms -> Res.string.luna_shell_dest_bots_rooms
        LunaDestination.Inbox -> Res.string.luna_shell_dest_inbox
        LunaDestination.Scheduled -> Res.string.luna_shell_dest_scheduled
        LunaDestination.SkillsTools -> Res.string.luna_shell_dest_skills_tools
        LunaDestination.Plugins -> Res.string.luna_shell_dest_plugins
        LunaDestination.Config -> Res.string.luna_shell_dest_config
        LunaDestination.InsightsUsage -> Res.string.luna_shell_dest_insights_usage
        LunaDestination.Magpie -> Res.string.luna_shell_dest_magpie
        LunaDestination.Settings -> Res.string.luna_shell_dest_settings
    }

/** The destination's tint, one of the theme's seven: its circle on the menu and the wide sidebar. */
@Composable
fun LunaDestination.tint(): Color = Theme[colors][
    when (this) {
        LunaDestination.Today -> tintAmber
        LunaDestination.Chats -> tintPeriwinkle
        LunaDestination.BotsRooms -> tintLilac
        LunaDestination.Inbox -> tintSky
        LunaDestination.Scheduled -> tintRose
        LunaDestination.SkillsTools -> tintMint
        LunaDestination.Plugins -> tintAmber
        LunaDestination.Config -> tintPeriwinkle
        LunaDestination.InsightsUsage -> tintSky
        LunaDestination.Magpie -> tintLilac
        LunaDestination.Settings -> tintSilver
    },
]

/**
 * Every destination in the order Edit this menu left them ([order], by name; ones it doesn't name keep their usual
 * place after the named ones of their group). Groups stay in their order: the main places, Hermes's, then Settings.
 */
fun lunaMenuOrder(order: List<String>): List<LunaDestination> {
    val rank = order.withIndex().associate { (i, name) -> name to i }
    return LunaDestination.entries.sortedWith(
        compareBy<LunaDestination> { it.group.ordinal }.thenBy { rank[it.name] ?: (order.size + it.ordinal) },
    )
}

/**
 * Whether [destination] is hidden: Edit this menu hid it, or every old sidebar page it stands for is hidden in
 * Settings › Sidebar pages ([sidebarNavHidden]). Settings never is.
 */
fun lunaMenuHides(destination: LunaDestination, hidden: List<String>, sidebarNavHidden: List<String>): Boolean =
    destination.hideable && (
        destination.name in hidden ||
            destination.pages.isNotEmpty() && destination.pages.all { it.name in sidebarNavHidden }
        )

/**
 * The menu's tiles as [settings] leave them: in their order, without the hidden ones, and without what this device
 * can't open ([available]: the Inbox needs push on a desktop).
 */
fun lunaMenuShown(settings: AppSettings?, available: (LunaDestination) -> Boolean = { true }): List<LunaDestination> =
    lunaMenuOrder(settings?.lunaMenuOrder.orEmpty()).filter { dest ->
        available(dest) && (settings == null || !lunaMenuHides(dest, settings.lunaMenuHidden, settings.sidebarNavHidden))
    }

/** [destination] moved one place up ([up]) or down within its group, as the full order to save. */
fun lunaMenuMoved(order: List<String>, destination: LunaDestination, up: Boolean): List<String> {
    val all = lunaMenuOrder(order).toMutableList()
    val at = all.indexOf(destination)
    val to = if (up) at - 1 else at + 1
    if (to !in all.indices || all[to].group != destination.group) return all.map { it.name }
    all[at] = all[to]
    all[to] = destination
    return all.map { it.name }
}

/** [destination] shown on the menu or hidden from it; showing it also shows the old sidebar pages it stands for. */
fun AppSettings.withLunaMenuShown(destination: LunaDestination, shown: Boolean): AppSettings {
    if (!destination.hideable) return this
    val pages = destination.pages.map { it.name }
    return if (shown) {
        copy(lunaMenuHidden = lunaMenuHidden - destination.name, sidebarNavHidden = sidebarNavHidden - pages.toSet())
    } else {
        copy(lunaMenuHidden = (lunaMenuHidden + destination.name).distinct())
    }
}

/** The menu back to its usual order with every page shown. */
fun AppSettings.withLunaMenuReset(): AppSettings = copy(
    lunaMenuOrder = emptyList(),
    lunaMenuHidden = emptyList(),
    sidebarNavHidden = sidebarNavHidden - LunaDestination.entries.flatMap { d -> d.pages.map { it.name } }.toSet(),
)
