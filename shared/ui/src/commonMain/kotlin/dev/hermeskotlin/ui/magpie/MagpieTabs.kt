package dev.hermeskotlin.ui.magpie

import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Boxes
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.ChartLine
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Gauge
import com.composables.icons.lucide.GitMerge
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.LibraryBig
import com.composables.icons.lucide.ListOrdered
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.RadioTower
import com.composables.icons.lucide.Ruler
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Wrench
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.StringResource

/** The Magpie page's three groups of tabs, as the desktop page's tab bar groups them. */
enum class MagpieGroup(val label: StringResource, val icon: ImageVector) {
    Usage(Res.string.magpie_group_usage, Lucide.ChartColumn),
    Accounts(Res.string.magpie_group_accounts, Lucide.Layers),
    Gateway(Res.string.magpie_group_gateway, Lucide.Server),
}

/**
 * The Magpie page's tabs, the desktop page's eighteen, in its order: each with its group, name, one-line [hint] and
 * icon. Each tab reads its own routes of the plugin, so one that fails leaves the others working.
 */
enum class MagpieTab(val group: MagpieGroup, val label: StringResource, val hint: StringResource, val icon: ImageVector) {
    Overview(MagpieGroup.Usage, Res.string.magpie_tab_overview, Res.string.magpie_hint_overview, Lucide.LayoutDashboard),
    Live(MagpieGroup.Usage, Res.string.magpie_tab_live, Res.string.magpie_hint_live, Lucide.RadioTower),
    Traffic(MagpieGroup.Usage, Res.string.magpie_tab_traffic, Res.string.magpie_hint_traffic, Lucide.ChartLine),
    Models(MagpieGroup.Usage, Res.string.magpie_tab_models, Res.string.magpie_hint_models, Lucide.Boxes),
    Chats(MagpieGroup.Usage, Res.string.magpie_tab_chats, Res.string.magpie_hint_chats, Lucide.MessagesSquare),
    Context(MagpieGroup.Usage, Res.string.magpie_tab_context, Res.string.magpie_hint_context, Lucide.Ruler),
    Requests(MagpieGroup.Usage, Res.string.magpie_tab_requests, Res.string.magpie_hint_requests, Lucide.ListOrdered),
    Quotas(MagpieGroup.Accounts, Res.string.magpie_tab_quotas, Res.string.magpie_hint_quotas, Lucide.Gauge),
    Providers(MagpieGroup.Accounts, Res.string.magpie_tab_providers, Res.string.magpie_hint_providers, Lucide.Plug),
    Routing(MagpieGroup.Accounts, Res.string.magpie_tab_routing, Res.string.magpie_hint_routing, Lucide.GitMerge),
    Gateway(MagpieGroup.Gateway, Res.string.magpie_tab_gateway, Res.string.magpie_hint_gateway, Lucide.Server),
    Agents(MagpieGroup.Gateway, Res.string.magpie_tab_agents, Res.string.magpie_hint_agents, Lucide.Bot),
    Tools(MagpieGroup.Gateway, Res.string.magpie_tab_tools, Res.string.magpie_hint_tools, Lucide.Wrench),
    Library(MagpieGroup.Gateway, Res.string.magpie_tab_library, Res.string.magpie_hint_library, Lucide.BookOpen),
    Privacy(MagpieGroup.Gateway, Res.string.magpie_tab_privacy, Res.string.magpie_hint_privacy, Lucide.Shield),
    Voice(MagpieGroup.Gateway, Res.string.magpie_tab_voice, Res.string.magpie_hint_voice, Lucide.Mic),
    Playground(MagpieGroup.Gateway, Res.string.magpie_tab_playground, Res.string.magpie_hint_playground, Lucide.FlaskConical),
    Catalogue(MagpieGroup.Gateway, Res.string.magpie_tab_catalogue, Res.string.magpie_hint_catalogue, Lucide.LibraryBig),
    ;

    companion object {
        /** [group]'s tabs, in order. */
        fun of(group: MagpieGroup): List<MagpieTab> = entries.filter { it.group == group }
    }
}
