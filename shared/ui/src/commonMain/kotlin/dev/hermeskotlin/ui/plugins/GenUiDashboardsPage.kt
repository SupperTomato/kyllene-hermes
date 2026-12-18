package dev.hermeskotlin.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.CloudOff
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.LayoutDashboard
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.plugins.DashboardPlugin
import dev.hermeskotlin.core.plugins.GENUI_PLUGIN
import dev.hermeskotlin.core.plugins.GENUI_TODAY
import dev.hermeskotlin.core.plugins.GenUiApi
import dev.hermeskotlin.core.plugins.GenUiDashboard
import dev.hermeskotlin.core.plugins.GenUiDashboardLink
import dev.hermeskotlin.core.plugins.PluginTab
import dev.hermeskotlin.core.plugins.genUiDashboardLink
import dev.hermeskotlin.core.plugins.genUiDashboardRoute
import dev.hermeskotlin.core.plugins.GenUiDashboardStatus
import dev.hermeskotlin.core.plugins.dashboardStatus
import dev.hermeskotlin.core.plugins.dashboards
import dev.hermeskotlin.core.plugins.refreshDashboard
import dev.hermeskotlin.core.plugins.today
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.SystemBrowserUriHandler
import dev.hermeskotlin.ui.admin.LunaHermesBar
import dev.hermeskotlin.ui.admin.LunaHermesCard
import dev.hermeskotlin.ui.admin.LunaHermesDivider
import dev.hermeskotlin.ui.admin.LunaHermesEdge
import dev.hermeskotlin.ui.admin.LunaHermesLabel
import dev.hermeskotlin.ui.admin.LunaHermesLinkRow
import dev.hermeskotlin.ui.admin.LunaHermesNotice
import dev.hermeskotlin.ui.admin.LunaHermesTone
import dev.hermeskotlin.ui.components.EmptyState
import dev.hermeskotlin.ui.components.ListSkeleton
import dev.hermeskotlin.ui.components.relativeTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.LunaTone
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Instant

/*
 * Hermes GenUI's dashboards in Plugins (upstream #698): Today and the saved dashboards of the selected profile, each
 * with its snapshot status and an explicit Refresh. Read only while a page is on screen and the app is in front;
 * nothing polls in the background.
 */

/** The app's GenUI client; null in a partial graph (previews, some tests), where GenUI opens like any plugin. */
@Composable
internal fun rememberGenUiApi(): GenUiApi? =
    remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<GenUiApi>() }.getOrNull() }

/**
 * The Plugins page with GenUI's own destination: tapping Hermes GenUI opens its dashboards here instead of a
 * dashboard page (the plugin declares none). [plugins] draws the list with the tap it's given.
 */
@Composable
internal fun GenUiPluginsHost(
    gateway: SavedGateway,
    profile: String?,
    onOpenPlugin: (DashboardPlugin) -> Unit,
    plugins: @Composable (onOpenPlugin: (DashboardPlugin) -> Unit) -> Unit,
) {
    val api = rememberGenUiApi()
    var genUiOpen by remember(gateway.gatewayUrl, profile) { mutableStateOf(false) }
    if (genUiOpen && api != null) {
        GenUiDashboardsPage(
            api, gateway.gatewayUrl, profile, onBack = { genUiOpen = false },
            // The Webapp at the gateway's own address opens in the app's plugin viewer, as a plugin's page does.
            onOpenInApp = { route, title -> onOpenPlugin(DashboardPlugin(GENUI_PLUGIN, label = title, tab = PluginTab(route))) },
        )
    } else {
        plugins { plugin -> if (plugin.name == GENUI_PLUGIN && api != null) genUiOpen = true else onOpenPlugin(plugin) }
    }
}

@Composable
internal fun GenUiDashboardsPage(
    api: GenUiApi,
    gateway: GatewayUrl,
    profile: String?,
    onBack: () -> Unit,
    onOpenInApp: (route: String, title: String) -> Unit,
) {
    val browser = LocalUriHandler.current
    key(gateway, profile) {
        var selected by remember { mutableStateOf<GenUiDashboard?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        val index by produceState<GenUiDashboardIndexState?>(null, retry) {
            value = null
            val today = api.today(gateway, profile)
            val pages = api.dashboards(gateway, profile)
            val title = (today as? ApiResult.Success)?.value?.title?.takeIf { it.isNotBlank() }
            value = GenUiDashboardIndexState(
                listOfNotNull(title?.let { GenUiDashboard(GENUI_TODAY, it, GENUI_TODAY) }) +
                    (pages as? ApiResult.Success)?.value.orEmpty(),
                failed = today !is ApiResult.Success || pages !is ApiResult.Success,
            )
        }
        PlatformBackHandler(enabled = true) { if (selected == null) onBack() else selected = null }
        val page = selected
        if (page == null) {
            GenUiDashboardIndex(index?.entries.orEmpty(), index == null, index?.failed == true, onBack, { retry++ }) { selected = it }
        } else key(page.slug) {
            val title = page.title.ifBlank { page.slug }
            // Web Access is the gateway's, read once per dashboard opened; the link carries the chosen profile.
            val link by produceState<GenUiWebappLink?>(null) {
                val config = rememberedConfigApi()?.values(gateway, null)
                value = when (config) {
                    is ApiResult.Success -> genUiDashboardLink(gateway, config.value, profile, page.slug)
                        ?.let { GenUiWebappLink.Ready(it) } ?: GenUiWebappLink.Off
                    else -> GenUiWebappLink.Unknown
                }
            }
            fun open(found: GenUiDashboardLink) {
                when {
                    found.inApp -> onOpenInApp(genUiDashboardRoute(profile, page.slug), title)
                    browser is SystemBrowserUriHandler -> browser.openInSystemBrowser(found.url)
                    else -> runCatching { browser.openUri(found.url) }
                }
            }
            // Choosing a dashboard shows it, as the Webapp's sidebar does; its status stays here underneath.
            var opened by remember { mutableStateOf(false) }
            LaunchedEffect(link) {
                val ready = link as? GenUiWebappLink.Ready ?: return@LaunchedEffect
                if (!opened) {
                    opened = true
                    open(ready.link)
                }
            }
            GenUiDashboardStatusPage(api, gateway, profile, page, onBack = { selected = null }) {
                GenUiWebappRow(link) { (link as? GenUiWebappLink.Ready)?.let { open(it.link) } }
            }
        }
    }
}

private data class GenUiDashboardIndexState(val entries: List<GenUiDashboard>, val failed: Boolean)

/** The list: Today first, then the saved dashboards, one link each; why it's short when GenUI couldn't be read. */
@Composable
internal fun GenUiDashboardIndex(
    entries: List<GenUiDashboard>,
    loading: Boolean,
    failed: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    open: (GenUiDashboard) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LunaHermesBar(stringResource(Res.string.port4_genui4_title), onBack = onBack, subtitle = stringResource(Res.string.port4_genui4_dashboards_detail))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> ListSkeleton(rows = 3)
                entries.isEmpty() && failed -> EmptyState(Lucide.CloudOff, stringResource(Res.string.port4_genui4_dashboards_failed), stringResource(Res.string.port4_genui4_dashboards_failed_detail), error = true) {
                    Button(stringResource(Res.string.app_try_again), onClick = onRetry, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
                }
                entries.isEmpty() -> EmptyState(Lucide.LayoutDashboard, stringResource(Res.string.port4_genui4_dashboards_empty), stringResource(Res.string.port4_genui4_dashboards_empty_detail))
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = LunaHermesEdge, end = LunaHermesEdge, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "label") { LunaHermesLabel(stringResource(Res.string.port4_genui4_dashboards), count = entries.size) }
                    item(key = "list") {
                        LunaHermesCard {
                            entries.forEachIndexed { index, entry ->
                                if (index > 0) LunaHermesDivider()
                                val today = entry.slug == GENUI_TODAY
                                LunaHermesLinkRow(
                                    title = entry.title.ifBlank { entry.slug },
                                    detail = stringResource(if (today) Res.string.port4_genui4_today_detail else Res.string.port4_genui4_saved_detail),
                                    icon = if (today) Lucide.Sun else Lucide.LayoutDashboard,
                                    tone = if (today) LunaTone.Amber else LunaTone.Sky,
                                ) { open(entry) }
                            }
                        }
                    }
                    if (failed) item(key = "failed") {
                        LunaHermesNotice(Lucide.TriangleAlert, stringResource(Res.string.port4_genui4_dashboards_partial), LunaHermesTone.Warn) {
                            Button(stringResource(Res.string.app_try_again), onClick = onRetry, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                        }
                    }
                }
            }
        }
    }
}

/** One dashboard's snapshot status and Refresh; while a refresh runs, its status is checked every 5 s, in front only. */
@Composable
private fun GenUiDashboardStatusPage(
    api: GenUiApi,
    gateway: GatewayUrl,
    profile: String?,
    page: GenUiDashboard,
    onBack: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf<GenUiDashboardStatus?>(null) }
    var readFailed by remember { mutableStateOf(false) }
    var refreshFailed by remember { mutableStateOf(false) }
    var check by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(true) }
    var requesting by remember { mutableStateOf(false) }
    LaunchedEffect(check) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val response = api.dashboardStatus(gateway, profile, page.slug)
                ensureActive()
                if (response is ApiResult.Success) status = response.value
                readFailed = response !is ApiResult.Success
                if (!readFailed) refreshFailed = false
                checking = false
                if (readFailed || status?.refreshing != true) break
                delay(5_000)
            } while (true)
        }
    }
    GenUiDashboardStatusView(
        title = page.title.ifBlank { page.slug },
        status = status,
        checking = checking,
        readFailed = readFailed,
        refreshFailed = refreshFailed,
        requesting = requesting,
        onBack = onBack,
        onCheck = {
            checking = true
            check++
        },
        onRefresh = {
            if (!requesting && !checking && status?.refreshing != true) {
                requesting = true
                scope.launch {
                    try {
                        // One POST per tap at most: a second tap while this one is out is ignored above.
                        val reply = api.refreshDashboard(gateway, profile, page.slug)
                        ensureActive()
                        if (reply is ApiResult.Success) {
                            status = reply.value
                            if (reply.value.refreshing) check++
                        } else refreshFailed = true
                    } finally {
                        requesting = false
                    }
                }
            }
        },
        extra = extra,
    )
}

/** Whether this gateway's Hermes Webapp can show the dashboard: not read yet, unknown, off, or here. */
internal sealed interface GenUiWebappLink {
    data object Unknown : GenUiWebappLink
    data object Off : GenUiWebappLink
    data class Ready(val link: GenUiDashboardLink) : GenUiWebappLink
}

/** The way to the dashboard itself: Open in the Webapp, or what's missing for it when Web Access is off. */
@Composable
internal fun GenUiWebappRow(link: GenUiWebappLink?, onOpen: () -> Unit) {
    when (link) {
        is GenUiWebappLink.Ready -> Button(
            stringResource(if (link.link.inApp) Res.string.port4_genui4_open_dashboard else Res.string.port4_genui4_open_in_browser),
            onClick = onOpen,
            variant = ButtonVariant.Primary,
            leadingIcon = if (link.link.inApp) Lucide.LayoutDashboard else Lucide.ExternalLink,
            modifier = Modifier.fillMaxWidth(),
        )
        GenUiWebappLink.Off -> LunaHermesNotice(Lucide.Info, stringResource(Res.string.port4_genui4_webapp_off), LunaHermesTone.Info)
        GenUiWebappLink.Unknown -> LunaHermesNotice(Lucide.Info, stringResource(Res.string.port4_genui4_webapp_unknown), LunaHermesTone.Info)
        null -> Unit
    }
}

/** The app's config client (Web Access lives in the gateway's config); null in a partial graph. */
private fun rememberedConfigApi(): dev.hermeskotlin.core.config.ConfigApi? =
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<dev.hermeskotlin.core.config.ConfigApi>() }.getOrNull()

/** The status page as drawn, from plain values, so a preview or snapshot can show each state. */
@Composable
internal fun GenUiDashboardStatusView(
    title: String,
    status: GenUiDashboardStatus?,
    checking: Boolean,
    readFailed: Boolean,
    refreshFailed: Boolean,
    requesting: Boolean,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onRefresh: () -> Unit,
    extra: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        LunaHermesBar(title, onBack = onBack, subtitle = stringResource(Res.string.port4_genui4_dashboard_subtitle))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = LunaHermesEdge, end = LunaHermesEdge, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (status == null && checking) item(key = "spinner") {
                Box(Modifier.fillMaxWidth().padding(24.dp)) { Spinner(Modifier.align(Alignment.Center).size(20.dp)) }
            }
            if (status != null) item(key = "snapshot") {
                LunaHermesLabel(stringResource(Res.string.port4_genui4_snapshot))
                LunaHermesCard(padding = 14.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(genUiSnapshotWords(status.at), style = Theme[typography][body], color = Theme[colors][text])
                            if (status.refreshing && !readFailed) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Spinner(Modifier.size(14.dp))
                                Text(stringResource(Res.string.port4_genui4_refreshing), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                            }
                        }
                        // Refresh sits with the snapshot it replaces; while one runs it waits.
                        if (!readFailed && !refreshFailed) Button(
                            stringResource(Res.string.port4_genui4_refresh),
                            onClick = onRefresh,
                            enabled = !checking && !status.refreshing,
                            loading = requesting,
                            variant = ButtonVariant.Secondary,
                            size = ButtonSize.Small,
                            leadingIcon = Lucide.RefreshCw,
                        )
                    }
                }
            }
            status?.error?.takeIf { it.isNotBlank() }?.let { error ->
                item(key = "error") { LunaHermesNotice(Lucide.CircleAlert, error, LunaHermesTone.Bad) }
            }
            if (readFailed || refreshFailed) item(key = "check") {
                LunaHermesNotice(
                    Lucide.TriangleAlert,
                    stringResource(if (refreshFailed) Res.string.port4_genui4_refresh_unconfirmed else Res.string.port4_genui4_status_failed),
                    LunaHermesTone.Warn,
                )
                Box(Modifier.padding(top = 8.dp)) {
                    Button(stringResource(Res.string.port4_genui4_check_status), onCheck, enabled = !checking, variant = ButtonVariant.Secondary, leadingIcon = Lucide.RefreshCw)
                }
            }
            // The dashboard itself, last: opening it is what's left once its status reads well.
            item(key = "extra") { Box(Modifier.padding(top = 6.dp)) { extra() } }
        }
    }
}


/** "Last snapshot: 5m ago", from GenUI's ISO time; the time as written when it isn't one; "none yet" without one. */
@Composable
private fun genUiSnapshotWords(at: String?): String {
    if (at.isNullOrBlank()) return stringResource(Res.string.port4_genui4_snapshot_none)
    val seconds = remember(at) { runCatching { Instant.parse(at).toEpochMilliseconds() / 1000.0 }.getOrNull() }
        ?: return stringResource(Res.string.port4_genui4_snapshot_at, at)
    return when (val age = relativeTime(seconds)) {
        "now", "" -> stringResource(Res.string.port4_genui4_snapshot_now)
        else -> stringResource(Res.string.port4_genui4_snapshot_ago, age)
    }
}
