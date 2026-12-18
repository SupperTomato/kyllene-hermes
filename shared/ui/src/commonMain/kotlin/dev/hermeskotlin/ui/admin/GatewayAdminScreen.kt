package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.Anchor
import com.composables.icons.lucide.Webhook
import com.composables.icons.lucide.Route
import com.composables.icons.lucide.SquareKanban
import com.composables.icons.lucide.Chrome
import com.composables.icons.lucide.Import
import com.composables.icons.lucide.FolderOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageCircle
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Puzzle
import com.composables.icons.lucide.ScrollText
import com.composables.icons.lucide.ServerCog
import com.composables.icons.lucide.SquareTerminal
import com.composables.icons.lucide.Terminal
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.gateways.savedLabel
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The parts of gateway admin, each a page of its own. */
enum class AdminSection(val title: StringResource, val detail: StringResource, val icon: ImageVector) {
    Maintenance(Res.string.gwadmin_maintenance, Res.string.gwadmin_maintenance_detail, Lucide.Activity),
    Logs(Res.string.gwadmin_logs, Res.string.gwadmin_logs_detail, Lucide.ScrollText),
    Console(Res.string.gwadmin_console, Res.string.gwadmin_console_detail, Lucide.SquareTerminal),
    Cli(Res.string.gwa3_cli, Res.string.gwa3_cli_detail, Lucide.Terminal),
    Operations(Res.string.gwa3_ops, Res.string.gwa3_ops_detail, Lucide.Wrench),
    Hooks(Res.string.gwa3_hooks, Res.string.gwa3_hooks_detail, Lucide.Anchor),
    Webhooks(Res.string.gwa3_webhooks, Res.string.gwa3_webhooks_detail, Lucide.Webhook),
    Providers(Res.string.gwadmin_providers, Res.string.gwadmin_providers_detail, Lucide.Cpu),
    Keys(Res.string.gwadmin_keys, Res.string.gwadmin_keys_detail, Lucide.KeyRound),
    Mcp(Res.string.gwadmin_mcp, Res.string.gwadmin_mcp_detail, Lucide.Plug),
    Memory(Res.string.gwadmin_memory_title, Res.string.gwadmin_memory_detail, Lucide.Brain),
    Messaging(Res.string.gwadmin_messaging, Res.string.gwadmin_messaging_detail, Lucide.MessageCircle),
    Plugins(Res.string.gwadmin_plugins, Res.string.gwadmin_plugins_detail, Lucide.Puzzle),
    Presets(Res.string.gwa3_presets, Res.string.gwa3_presets_detail, Lucide.Route),
    Kanban(Res.string.gwa3_kanban, Res.string.gwa3_kanban_detail, Lucide.SquareKanban),
    Browser(Res.string.gwa3_browser, Res.string.gwa3_browser_detail, Lucide.Chrome),
    Sessions(Res.string.gwadmin_sessions, Res.string.gwadmin_sessions_detail, Lucide.MessagesSquare),
    Import(Res.string.gwa3_import, Res.string.gwa3_import_detail, Lucide.Import),
    Terminal(Res.string.port3term_title, Res.string.port3term_detail, Lucide.Terminal),
    Files(Res.string.files3_title, Res.string.files3_detail, Lucide.FolderOpen),
}

/** The hub's groups, in order; every part is in one. */
internal val AdminHubGroups: List<Pair<StringResource, List<AdminSection>>> = listOf(
    Res.string.luna_hermes_admin_running to listOf(AdminSection.Maintenance, AdminSection.Logs, AdminSection.Console, AdminSection.Cli, AdminSection.Operations, AdminSection.Terminal, AdminSection.Files),
    Res.string.luna_hermes_admin_models to listOf(AdminSection.Providers, AdminSection.Keys, AdminSection.Presets),
    Res.string.luna_hermes_admin_connections to listOf(AdminSection.Mcp, AdminSection.Messaging, AdminSection.Webhooks, AdminSection.Hooks, AdminSection.Browser),
    Res.string.luna_hermes_admin_agent to listOf(AdminSection.Memory, AdminSection.Plugins, AdminSection.Kanban),
    Res.string.luna_hermes_admin_chats to listOf(AdminSection.Sessions, AdminSection.Import),
)

/** The tint of a part's icon: one per kind of work, so the hub reads at a glance. */
internal val AdminSection.tone: dev.hermeskotlin.ui.settings.LunaTone
    get() = when (this) {
        AdminSection.Maintenance, AdminSection.Operations -> dev.hermeskotlin.ui.settings.LunaTone.Mint
        AdminSection.Logs, AdminSection.Console, AdminSection.Cli, AdminSection.Terminal -> dev.hermeskotlin.ui.settings.LunaTone.Silver
        AdminSection.Files, AdminSection.Import, AdminSection.Sessions -> dev.hermeskotlin.ui.settings.LunaTone.Sky
        AdminSection.Providers, AdminSection.Presets -> dev.hermeskotlin.ui.settings.LunaTone.Periwinkle
        AdminSection.Keys -> dev.hermeskotlin.ui.settings.LunaTone.Amber
        AdminSection.Mcp, AdminSection.Webhooks, AdminSection.Hooks, AdminSection.Browser, AdminSection.Messaging -> dev.hermeskotlin.ui.settings.LunaTone.Rose
        AdminSection.Memory, AdminSection.Plugins, AdminSection.Kanban -> dev.hermeskotlin.ui.settings.LunaTone.Lilac
    }

/**
 * Settings › Gateway admin: keeping [gateway] and its Hermes running from the app, for the profile the chats use
 * ([profile], null for the launch profile). Back goes from a page to this list, then out.
 */
@Composable
fun GatewayAdminScreen(gateway: SavedGateway, profile: String?, onBack: () -> Unit, onOpenSession: ((String, String?) -> Unit)? = null) {
    var open by rememberSaveable(gateway.url) { mutableStateOf<String?>(null) }
    val section = open?.let { name -> AdminSection.entries.firstOrNull { it.name == name } }
    val back = { if (section != null) open = null else onBack() }
    PlatformBackHandler(enabled = true, onBack = back)
    val url = gateway.gatewayUrl
    // The sign-in ending closes admin: the app asks for it again on its own.
    val expired = onBack
    when (section) {
        null -> AdminHubView(subtitle = listOfNotNull(gateway.savedLabel(), profile).joinToString(" · "), onBack = onBack, onOpen = { open = it.name })
        AdminSection.Maintenance -> MaintenancePage(url, profile, back, expired, onOpen = { open = it.name })
        AdminSection.Logs -> LogsPage(url, profile, back, expired)
        AdminSection.Console -> ConsolePage(url, profile, back)
        AdminSection.Providers -> ProvidersPage(url, profile, back, expired)
        AdminSection.Keys -> KeysPage(url, profile, back, expired)
        AdminSection.Mcp -> McpPage(url, profile, back, expired)
        AdminSection.Memory -> MemoryPage(url, profile, back, expired)
        AdminSection.Messaging -> MessagingPage(url, profile, back, expired)
        AdminSection.Plugins -> PluginMarketPage(url, profile, back, expired)
        AdminSection.Sessions -> HousekeepingPage(url, profile, back, expired, onOpenImport = { open = AdminSection.Import.name })
        AdminSection.Cli -> CliPage(url, profile, back, expired)
        AdminSection.Operations -> OperationsPage(url, profile, back, expired)
        AdminSection.Hooks -> ShellHooksPage(url, profile, back, expired)
        AdminSection.Webhooks -> WebhooksPage(url, profile, back, expired)
        AdminSection.Presets -> DelegationPresetsPage(url, profile, back, expired)
        AdminSection.Kanban -> KanbanFleetPage(url, profile, back, expired)
        AdminSection.Browser -> BrowserCdpPage(url, profile, back, expired)
        AdminSection.Import -> ForeignImportPage(url, profile, back, expired, onOpenSession?.let { open -> { id, title -> onBack(); open(id, title) } })
        AdminSection.Terminal -> dev.hermeskotlin.ui.terminal.TerminalPage(url, profile, back)
        AdminSection.Files -> dev.hermeskotlin.ui.files.FilesManagerPage(url, profile, back)
    }
}

/** The hub: what admin is for, then its parts in groups, a tinted icon each. */
@Composable
internal fun AdminHubView(subtitle: String, onBack: () -> Unit, onOpen: (AdminSection) -> Unit) {
    AdminScaffold(stringResource(Res.string.gwadmin_title), onBack, subtitle = subtitle) {
        AdminHint(stringResource(Res.string.gwadmin_hub_intro))
        for ((group, sections) in AdminHubGroups) {
            Section(stringResource(group)) {
                sections.forEachIndexed { i, s ->
                    if (i > 0) Divider()
                    LunaHermesLinkRow(stringResource(s.title), stringResource(s.detail), s.icon, s.tone, onClick = { onOpen(s) })
                }
            }
        }
    }
}

/** Which of this area's pages is open over Settings; held here so Settings needs only a few lines for them. */
class GatewayAdminPages {
    var admin by mutableStateOf(false)
    var diagnostics by mutableStateOf(false)
    val open: Boolean get() = admin || diagnostics
}

/** Saved across rotation: only which page is open, never what was typed in it. */
@Composable
fun rememberGatewayAdminPages(): GatewayAdminPages = rememberSaveable(
    saver = androidx.compose.runtime.saveable.listSaver(
        save = { listOf(it.admin, it.diagnostics) },
        restore = { saved -> GatewayAdminPages().apply { admin = saved[0]; diagnostics = saved[1] } },
    ),
) { GatewayAdminPages() }

/** The rows Settings shows for this area: Gateway admin, and the diagnostics log. */
@Composable
fun GatewayAdminSettingsRows(pages: GatewayAdminPages) {
    NavRow(stringResource(Res.string.gwadmin_title), stringResource(Res.string.gwadmin_settings_detail), Lucide.ServerCog, onClick = { pages.admin = true })
    Divider()
    NavRow(stringResource(Res.string.gwadmin_diagnostics), stringResource(Res.string.gwadmin_diagnostics_detail), Lucide.Bug, onClick = { pages.diagnostics = true })
}

/** The pages themselves, drawn over Settings when open. */
@Composable
fun GatewayAdminOverlays(pages: GatewayAdminPages, gateway: SavedGateway, profile: String?, onOpenSession: ((String, String?) -> Unit)? = null) {
    if (pages.admin) GatewayAdminScreen(gateway, profile, onBack = { pages.admin = false }, onOpenSession = onOpenSession)
    if (pages.diagnostics) DiagnosticsPage(onBack = { pages.diagnostics = false })
}
