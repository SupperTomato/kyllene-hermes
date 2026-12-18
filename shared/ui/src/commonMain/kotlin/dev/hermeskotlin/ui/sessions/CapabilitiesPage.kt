package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.ui.PageFoot
import dev.hermeskotlin.ui.PageRowHeight

import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.CopyableOnDesktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.hermeskotlin.designsystem.components.ScrollbarBox
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import dev.hermeskotlin.core.auth.BrowserSignIn
import dev.hermeskotlin.core.connection.GatewayConnection
import org.koin.mp.KoinPlatform
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.eyebrow
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.surface
import dev.hermeskotlin.designsystem.surface3
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.Ellipsis
import dev.hermeskotlin.designsystem.components.BottomSheet
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MinTouchTarget
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.SheetHeader
import dev.hermeskotlin.ui.PlatformBackHandler
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Store
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.capabilities.McpServer
import dev.hermeskotlin.core.capabilities.McpTestResult
import dev.hermeskotlin.core.capabilities.Skill
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.Switch
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.success
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.ListSkeleton
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The sidebar's Capabilities page, after Desktop's: the profile's skills, toolsets and MCP servers,
 * each with a switch. Changes are saved to the profile's config and apply from the next chat.
 */
@Composable
internal fun CapabilitiesPage(
    gateway: SavedGateway,
    profile: String?,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    /** The profile's display name, e.g. a bot's label; the hub and the uninstall sheet name it instead of [profile]. */
    profileLabel: String? = null,
    title: String = stringResource(Res.string.sessions_nav_capabilities),
    /** A line above the tabs, e.g. on when changes take effect. */
    note: String? = null,
    viewModel: CapabilitiesViewModel = koinViewModel(),
    hubViewModel: SkillsHubViewModel = koinViewModel(key = "skills-hub-${profile ?: "default"}"),
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val hub = hubViewModel.state.collectAsStateWithLifecycle().value
    var hubOpen by remember { mutableStateOf(false) }
    var uninstalling by remember { mutableStateOf<Skill?>(null) }
    val extras = dev.hermeskotlin.ui.skilltools.rememberSkillToolsPages()
    LaunchedEffect(gateway, profile) { viewModel.bind(gateway, profile) }
    // Consume before the callback: the route changes on it, and the view model outlives the screen,
    // so a stale flag must not bounce the next mount after a fresh sign-in.
    LaunchedEffect(state.sessionExpired) {
        if (state.sessionExpired) {
            viewModel.consumeSessionExpired()
            onSessionExpired()
        }
    }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4_000)
            viewModel.dismissMessage()
        }
    }
    // The hub's own state is watched here too: an uninstall runs from this page's list, with the hub page closed.
    LaunchedEffect(hubViewModel, profile, gateway) {
        hubViewModel.onSkillsChanged = viewModel::refresh
        hubViewModel.bind(gateway, profile)
    }
    LaunchedEffect(hub.sessionExpired, hubOpen) {
        if (hub.sessionExpired && !hubOpen) {
            hubViewModel.consumeSessionExpired()
            onSessionExpired()
        }
    }
    LaunchedEffect(hub.message) {
        if (hub.message != null) {
            delay(6_000)
            hubViewModel.dismissMessage()
        }
    }
    // Previews and Koin-less tests draw this page too: sign-in just does nothing there.
    val browser = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<BrowserSignIn>() }.getOrNull() }
    val connection = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GatewayConnection>() }.getOrNull() }
    val handler = LocalUriHandler.current
    val actions = remember(viewModel, gateway, profile, handler, connection, browser) {
        object : CapabilitiesActions by viewModel {
            override fun signIn(server: McpServer) {
                if (browser == null || connection == null) return
                viewModel.signIn(server, connection.state) { client, owner ->
                    browser.signInMcp(client, owner, server.name, handler::openUri)
                }
            }
            override fun openHub() { hubOpen = true }
            override fun uninstallSkill(skill: Skill) { uninstalling = skill }
        }
    }
    CapabilitiesView(
        state,
        viewModel.skillQuery,
        actions,
        hubOpen = hubOpen,
        onBack = onBack,
        title = title,
        note = note,
        hubMessage = hub.message.takeIf { !hubOpen },
        removing = hub.running,
        onDismissHubMessage = hubViewModel::dismissMessage,
        skillsTop = { dev.hermeskotlin.ui.skilltools.SkillUpkeepStrip(gateway, profile, extras, onSkillsChanged = viewModel::refresh) },
        mcpTop = { dev.hermeskotlin.ui.skilltools.McpReloadBanner(gateway, profile, refreshKey = state.servers) },
        onToolsetSetup = { extras.toolset = it },
    )
    dev.hermeskotlin.ui.skilltools.SkillToolsOverlays(extras, gateway, profile, onSkillsChanged = viewModel::refresh, onToolsetsChanged = viewModel::refresh)
    UninstallSheet(uninstalling, profileLabel ?: profile) { confirmed ->
        uninstalling?.let { if (confirmed) hubViewModel.uninstall(it.name) }
        uninstalling = null
    }
    // The skills search stays composed under the hub; it must not keep the keyboard and the typing.
    val focus = LocalFocusManager.current
    LaunchedEffect(hubOpen) { if (hubOpen) focus.clearFocus() }
    if (hubOpen) {
        PlatformBackHandler(enabled = true) { hubOpen = false }
        // The list beneath is hidden, not covered, so the hub sits on the same backdrop as any page.
        // This consumes taps, so one on a gap in the hub page doesn't reach that list.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
            SkillsHubPage(gateway, profile, profileLabel, onBack = { hubOpen = false }, onSessionExpired = onSessionExpired, viewModel = hubViewModel)
        }
    }
}

/** Asks before a hub skill is removed from the profile. [onResult] gets true to remove it. */
@Composable
private fun UninstallSheet(skill: Skill?, profile: String?, onResult: (Boolean) -> Unit) {
    var kept by remember { mutableStateOf(skill) }
    if (skill != null) kept = skill
    BottomSheet(visible = skill != null, onDismiss = { onResult(false) }) {
        val s = kept ?: return@BottomSheet
        SheetHeader(
            s.name,
            if (profile != null) {
                stringResource(Res.string.sessions_uninstall_skill_detail, s.name, profile)
            } else {
                stringResource(Res.string.sessions_uninstall_skill_main_detail, s.name)
            },
        )
        Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(stringResource(Res.string.sessions_uninstall), onClick = { onResult(true) }, variant = ButtonVariant.Danger)
            Button(stringResource(Res.string.common_cancel), onClick = { onResult(false) }, variant = ButtonVariant.Secondary)
        }
    }
}

/** What the Capabilities page can ask for; [CapabilitiesViewModel] does it all, previews nothing. */
interface CapabilitiesActions {
    fun selectTab(tab: CapabilityTab)
    fun refresh()
    fun setSkillEnabled(skill: Skill, enabled: Boolean)

    /** Locks a skill against the agent's own edits, or unlocks it. */
    fun setSkillLocked(skill: Skill, locked: Boolean) {}
    fun setToolsetEnabled(toolset: Toolset, enabled: Boolean)
    fun setServerEnabled(server: McpServer, enabled: Boolean)
    fun signIn(server: McpServer) {}
    fun testServer(server: McpServer)
    fun dismissMessage()

    /** Opens the skills hub page. */
    fun openHub() {}

    /** Asks to remove a skill the hub installed. */
    fun uninstallSkill(skill: Skill) {}
}

/** The Capabilities page's layout, apart from its view model, so previews can draw it from sample data. */
@Composable
internal fun CapabilitiesView(
    state: CapabilitiesUiState,
    skillQuery: TextFieldState,
    actions: CapabilitiesActions,
    onBack: () -> Unit,
    title: String = stringResource(Res.string.sessions_nav_capabilities),
    note: String? = null,
    /** A message from the hub, e.g. after an uninstall, shown with the page's own. */
    hubMessage: Said? = null,
    onDismissHubMessage: () -> Unit = {},
    /** Names of hub skills being removed; their "⋯" shows progress and can't be pressed. */
    removing: Set<String> = emptySet(),
    /** The hub page is drawn over this one: hide the list (kept, so it keeps its scroll) and keep screen readers off it. */
    hubOpen: Boolean = false,
    /** Drawn above the skills list (the curator, Teach a skill, Bundles). */
    skillsTop: (@Composable () -> Unit)? = null,
    /** Drawn above the MCP servers (the reload banner). */
    mcpTop: (@Composable () -> Unit)? = null,
    /** Opens a toolset's setup; null leaves the toolsets without a Set up button. */
    onToolsetSetup: ((Toolset) -> Unit)? = null,
) {
    // The shared rows (the curator, the reload banner) take their Luna look here.
    dev.hermeskotlin.ui.admin.LunaHermesLook {
    Column(Modifier.fillMaxSize().then(if (hubOpen) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier)) {
        dev.hermeskotlin.ui.admin.LunaHermesBar(title, onBack = onBack, subtitle = note ?: stringResource(Res.string.sessions_capabilities_detail))
        val tabNames = CapabilityTab.entries.associateWith { stringResource(it.label) }
        SegmentedControl(
            options = CapabilityTab.entries,
            selected = state.tab,
            onSelect = actions::selectTab,
            optionLabel = { tabNames.getValue(it) },
            // How many each tab holds, once loaded.
            optionBadge = { tab ->
                when (tab) {
                    CapabilityTab.Skills -> state.skills.items?.size
                    CapabilityTab.Tools -> state.toolsets.items?.size
                    CapabilityTab.Mcp -> state.servers.items?.size
                }?.toString()
            },
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (state.tab) {
                CapabilityTab.Skills -> SkillsTab(state, skillQuery, actions, removing, skillsTop)
                CapabilityTab.Tools -> TabList(state.toolsets, empty = stringResource(Res.string.sessions_no_toolsets), onRetry = actions::refresh) { toolsets ->
                    item(key = "note") { Hint(stringResource(Res.string.sessions_toolsets_hint)) }
                    item(key = "toolsets") {
                        RowCard(toolsets, key = { it.name }) { ToolsetRow(it, onToggle = { on -> actions.setToolsetEnabled(it, on) }, onSetup = onToolsetSetup?.let { open -> { open(it) } }) }
                    }
                }
                CapabilityTab.Mcp -> TabList(
                    state.servers,
                    empty = stringResource(Res.string.sessions_no_mcp_servers),
                    onRetry = actions::refresh,
                ) { servers ->
                    item(key = "note") { Hint(stringResource(Res.string.sessions_changes_next_chat)) }
                    mcpTop?.let { top -> item(key = "mcp-top") { top() } }
                    item(key = "servers") {
                        RowCard(servers, key = { it.name }) { server ->
                            ServerRow(
                                server,
                                test = state.tests[server.name],
                                testing = server.name in state.tests && state.tests[server.name] == null,
                                onToggle = { on -> actions.setServerEnabled(server, on) },
                                onTest = { actions.testServer(server) },
                                signingIn = state.signingIn,
                                onSignIn = { actions.signIn(server) },
                            )
                        }
                    }
                }
            }
        }
        state.message?.let { MessageBanner(it.text(), onDismiss = actions::dismissMessage, modifier = Modifier.padding(bottom = PageFoot)) }
        hubMessage?.let { MessageBanner(it.text(), onDismiss = onDismissHubMessage, modifier = Modifier.padding(bottom = PageFoot)) }
    }
    }
}

@Composable
private fun SkillsTab(state: CapabilitiesUiState, skillQuery: TextFieldState, actions: CapabilitiesActions, removing: Set<String>, top: (@Composable () -> Unit)? = null) {
    val query = skillQuery.text.toString().trim()
    val all = state.skills.items
    val groups = remember(all, query) { skillGroups(all.orEmpty(), query) }
    TabList(state.skills, empty = stringResource(Res.string.sessions_no_skills), onRetry = actions::refresh) { skills ->
        item(key = "search") {
            TextField(
                state = skillQuery,
                placeholder = pluralStringResource(Res.plurals.sessions_search_skills, skills.size, skills.size),
                leadingIcon = Lucide.Search,
                clearable = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        top?.let { content -> item(key = "skills-top") { content() } }
        item(key = "hub") {
            // The hub as a link card: where new skills come from.
            dev.hermeskotlin.designsystem.components.Surface(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                dev.hermeskotlin.ui.admin.LunaHermesLinkRow(
                    stringResource(Res.string.sessions_browse_hub),
                    null,
                    Lucide.Store,
                    dev.hermeskotlin.ui.settings.LunaTone.Lilac,
                    onClick = actions::openHub,
                )
            }
        }
        if (groups.isEmpty()) item(key = "none") { Hint(stringResource(Res.string.sessions_no_skills_match, query)) }
        groups.forEach { (key, inGroup) ->
            item(key = "c-$key") {
                // Uncategorised skills group under "other", which is said in the user's language; a category is the skill's own.
                val category = if (key == OTHER_CATEGORY) stringResource(Res.string.sessions_skills_other) else key
                // Sentence case, as every section label is, with how many it holds.
                dev.hermeskotlin.ui.admin.LunaHermesLabel(category.replaceFirstChar { it.uppercase() }, Modifier.padding(top = 22.dp), count = inGroup.size)
            }
            item(key = "g-$key") {
                RowCard(inGroup, key = { "s-${it.name}" }) { skill -> SkillRow(skill, removing = skill.name in removing, onToggle = { on -> actions.setSkillEnabled(skill, on) }, onMore = { actions.uninstallSkill(skill) }, onLock = { actions.setSkillLocked(skill, !skill.locked) }) }
            }
        }
    }
}

/**
 * Skills matching [query] (over name, description and category), grouped by category with
 * uncategorised ones last as "other". Categories are compared ignoring case, as their headers are
 * shown in capitals anyway, so "Research" and "research" are one group.
 */
internal fun skillGroups(skills: List<Skill>, query: String): Map<String, List<Skill>> =
    skills
        .filter { query.isEmpty() || listOfNotNull(it.name, it.description, it.category).any { f -> f.contains(query, ignoreCase = true) } }
        .groupBy { it.category?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: OTHER_CATEGORY }
        .toSortedMap(compareBy<String> { it == OTHER_CATEGORY }.thenBy { it })

/** The group uncategorised skills go in, last. */
internal const val OTHER_CATEGORY = "other"

/** A tab's loading, error and empty states around its list. */
@Composable
internal fun <T> TabList(loadable: Loadable<T>, empty: String, onRetry: () -> Unit, content: LazyListScope.(List<T>) -> Unit) {
    val items = loadable.items
    when {
        items == null && loadable.error != null -> EmptyState(Lucide.CloudOff, stringResource(Res.string.sessions_couldnt_load), loadable.error, error = true) {
            Button(stringResource(Res.string.sessions_try_again), onClick = onRetry, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
        }
        items == null -> ListSkeleton()
        items.isEmpty() -> Box(Modifier.fillMaxSize().padding(12.dp)) { ListNotice(empty) }
        // 4dp on top leaves room for a focused search field's ring, which the list would clip.
        else -> {
            val list = rememberLazyListState()
            ScrollbarBox(list, Modifier.fillMaxSize(), bottomInset = PageFoot) {
                LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = PageFoot)) {
                    content(items)
                }
            }
        }
    }
}

@Composable
private fun SkillRow(skill: Skill, removing: Boolean, onToggle: (Boolean) -> Unit, onMore: () -> Unit, onLock: (() -> Unit)? = null) {
    SwitchRow(
        title = skill.name,
        detail = skill.description.ifBlank { null },
        tag = when (skill.provenance) {
            "hub" -> stringResource(Res.string.sessions_skill_tag_hub)
            "agent" -> stringResource(Res.string.sessions_skill_tag_learned)
            "external" -> stringResource(Res.string.sessions_skill_tag_external)
            else -> null
        },
        // A skill the agent wrote itself.
        tagAccent = skill.provenance == "agent",
        checked = skill.enabled,
        onToggle = onToggle,
        onMore = onMore.takeIf { skill.provenance == "hub" },
        moreBusy = removing,
        lock = onLock?.let { toggle -> { dev.hermeskotlin.ui.skilltools.SkillLockButton(skill.name, skill.locked, toggle) } },
    )
}

@Composable
private fun ToolsetRow(toolset: Toolset, onToggle: (Boolean) -> Unit, onSetup: (() -> Unit)? = null) {
    SwitchRow(
        title = toolset.label,
        detail = toolset.description.ifBlank { null },
        tag = when {
            !toolset.configured -> stringResource(Res.string.sessions_toolset_needs_setup)
            toolset.tools.isNotEmpty() -> pluralStringResource(Res.plurals.sessions_tools_count, toolset.tools.size, toolset.tools.size)
            else -> null
        },
        checked = toolset.enabled,
        onToggle = onToggle,
        lock = onSetup?.let { open -> { dev.hermeskotlin.ui.skilltools.ToolsetSetupButton(toolset.label, needsSetup = !toolset.configured, onClick = open) } },
    )
}

@Composable
private fun ServerRow(
    server: McpServer, test: McpTestResult?, testing: Boolean, onToggle: (Boolean) -> Unit,
    onTest: () -> Unit, signingIn: String?, onSignIn: () -> Unit,
) {
    Column {
        SwitchRow(
            title = server.name,
            detail = server.target.ifBlank { null },
            tag = server.plugin?.let { stringResource(Res.string.sessions_mcp_from_plugin, it) } ?: server.transport,
            checked = server.enabled,
            // A plugin's server is the plugin's to switch.
            onToggle = onToggle.takeIf { server.plugin == null },
            lockedNote = server.plugin?.let { stringResource(Res.string.sessions_mcp_set_by_plugin, it) }
                ?: stringResource(Res.string.sessions_locked_note),
        )
        Column(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (server.auth == "oauth" && server.transport == "http") {
                val active = signingIn == server.name
                Button(
                    stringResource(if (active) Res.string.common_cancel else Res.string.signin_title),
                    onClick = onSignIn, enabled = active || signingIn == null,
                    variant = ButtonVariant.Outline, size = ButtonSize.Small,
                )
            }
            Button(stringResource(Res.string.sessions_mcp_test), onClick = onTest, variant = ButtonVariant.Outline, size = ButtonSize.Small, loading = testing)
            when {
                test == null -> Unit
                test.ok -> Text(
                    pluralStringResource(Res.plurals.sessions_mcp_connected_tools, test.tools.size, test.tools.size),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][success],
                )
                else -> {
                    val reason = test.error ?: stringResource(Res.string.sessions_mcp_connect_failed)
                    CopyableOnDesktop {
                        Text(
                            reason,
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][danger],
                        )
                    }
                }
            }
        }
    }
}

/** Rows on one glass card, a hairline inset to their words between each. */
@Composable
internal fun <T> RowCard(rows: List<T>, key: (T) -> Any, row: @Composable (T) -> Unit) {
    dev.hermeskotlin.ui.admin.LunaHermesCard {
        rows.forEachIndexed { i, item ->
            key(key(item)) {
                if (i > 0) dev.hermeskotlin.ui.admin.LunaHermesDivider()
                row(item)
            }
        }
    }
}

/**
 * The name with a small tag pill, the detail under it, a switch on the right; a row switched off
 * has its name in the secondary text. A null [onToggle] locks it, said as [lockedNote].
 * [tagAccent] (a skill the agent wrote itself, "learned") puts the tag in the accent.
 */
@Composable
private fun SwitchRow(
    title: String,
    detail: String?,
    tag: String?,
    checked: Boolean,
    onToggle: ((Boolean) -> Unit)?,
    tagAccent: Boolean = false,
    lockedNote: String = stringResource(Res.string.sessions_locked_note),
    /** A "⋯" button after the switch, for a row with more to do. */
    onMore: (() -> Unit)? = null,
    /** Swaps the "⋯" for a spinner of the same size while its action runs. */
    moreBusy: Boolean = false,
    /** A small button before the switch: a skill's lock, a toolset's Set up. */
    lock: (@Composable () -> Unit)? = null,
) {
    val lockedState = stringResource(if (checked) Res.string.sessions_switch_on_locked else Res.string.sessions_switch_off_locked, lockedNote)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = PageRowHeight)
            .then(
                if (onToggle != null) {
                    Modifier.handCursor().toggleable(value = checked, role = Role.Switch, onValueChange = onToggle)
                } else {
                    Modifier.semantics(mergeDescendants = true) { stateDescription = lockedState }
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = Theme[typography][dev.hermeskotlin.designsystem.body],
                    color = if (checked) Theme[colors][text] else Theme[colors][textSecondary],
                )
                tag?.let { Tag(it, accent = tagAccent) }
            }
            detail?.let {
                Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            if (onMore != null || lock != null) {
                dev.hermeskotlin.ui.admin.LunaHermesActions {
                    if (onMore != null) {
                        if (moreBusy) Box(Modifier.size(MinTouchTarget), contentAlignment = Alignment.Center) { Spinner(Modifier.size(16.dp)) }
                        else IconButton(Lucide.Ellipsis, contentDescription = stringResource(Res.string.sessions_more_for, title), onClick = onMore)
                    }
                    lock?.invoke()
                }
            }
        }
        Switch(checked)
    }
}

/** The design system's tag: raised glass, or gold for [accent] (a skill the agent learned). */
@Composable
internal fun Tag(text: String, accent: Boolean) {
    dev.hermeskotlin.designsystem.components.Tag(text, gold = accent)
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp))
}
