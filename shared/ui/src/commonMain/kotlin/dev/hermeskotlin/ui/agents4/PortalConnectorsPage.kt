package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.PlugZap
import com.composables.icons.lucide.Unplug
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.portal4.ConnectorAccount
import dev.hermeskotlin.core.portal4.ConnectorCatalogRow
import dev.hermeskotlin.core.portal4.ConnectorPolicy
import dev.hermeskotlin.core.portal4.ConnectorRow
import dev.hermeskotlin.core.portal4.ConnectorTool
import dev.hermeskotlin.core.portal4.PortalGatewayApi
import dev.hermeskotlin.core.portal4.PortalRpc
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.AdminAsk
import dev.hermeskotlin.ui.admin.AdminConfirmDialog
import dev.hermeskotlin.ui.admin.AdminField
import dev.hermeskotlin.ui.admin.AdminForm
import dev.hermeskotlin.ui.admin.AdminFormDialog
import dev.hermeskotlin.ui.admin.AdminHint
import dev.hermeskotlin.ui.admin.AdminItemRow
import dev.hermeskotlin.ui.admin.AdminScaffold
import dev.hermeskotlin.ui.admin.AdminValueRow
import dev.hermeskotlin.ui.admin.rememberAdminConfirm
import dev.hermeskotlin.ui.admin.rememberAdminForm
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The hosted connectors as read: the catalog, the accounts signed in, each app's state, and the tool policy. */
internal data class ConnectorsData(
    val catalog: List<ConnectorCatalogRow> = emptyList(),
    val accounts: List<ConnectorAccount> = emptyList(),
    val rows: List<ConnectorRow> = emptyList(),
    val policy: ConnectorPolicy? = null,
)

internal sealed interface ConnectorsLoad {
    data object Loading : ConnectorsLoad
    data object Unsupported : ConnectorsLoad
    /** The gateway isn't signed in to Nous Portal (`NEEDS_NOUS_AUTH`), or the Portal said no. */
    data class Refused(val reason: String?, val message: String) : ConnectorsLoad
    data class Ready(val data: ConnectorsData) : ConnectorsLoad
}

/**
 * Apps Hermes reaches through Nous Portal's hosted connectors (Gmail, Slack, Notion…), for the Nous account the
 * gateway is signed in to: browse the catalog, connect an app (its sign-in page opens in the browser), rename or
 * remove an account, and switch an app's tools on or off. Read while the page is open; after a connect it checks the
 * sign-in a few times, then stops. After hermes-conduit's HostedApps (MIT).
 */
@Composable
internal fun PortalConnectorsPage(gateway: GatewayUrl, onBack: () -> Unit) {
    val api = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<PortalGatewayApi>() }.getOrNull() }
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var reads by remember { mutableIntStateOf(0) }
    var load by remember { mutableStateOf<ConnectorsLoad>(ConnectorsLoad.Loading) }
    var note by remember { mutableStateOf<String?>(null) }
    var toolsOf by remember { mutableStateOf<String?>(null) }
    var tools by remember { mutableStateOf<List<ConnectorTool>?>(null) }
    LaunchedEffect(gateway, reads) {
        val a = api ?: return@LaunchedEffect
        load = ConnectorsLoad.Loading
        load = readConnectors(a)
    }
    LaunchedEffect(toolsOf) {
        tools = null
        val slug = toolsOf ?: return@LaunchedEffect
        tools = (api?.tools(slug) as? PortalRpc.Ok)?.value.orEmpty()
    }
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val removeTitle = stringResource(Res.string.pt4_conn_remove)
    val renameTitle = stringResource(Res.string.pt4_conn_rename)
    val aliasLabel = stringResource(Res.string.pt4_conn_alias)
    val save = stringResource(Res.string.pt4_save)
    val opened = stringResource(Res.string.pt4_conn_opened)
    val connected = stringResource(Res.string.pt4_conn_connected)
    val removeDetail = stringResource(Res.string.pt4_conn_remove_detail)
    PortalConnectorsView(
        load = load,
        note = note,
        toolsOf = toolsOf,
        tools = tools,
        onBack = onBack,
        onRefresh = { reads++ },
        onConnect = { slug ->
            scope.launch {
                val a = api ?: return@launch
                when (val op = a.connect(slug)) {
                    is PortalRpc.Ok -> {
                        val url = op.value.targets.firstNotNullOfOrNull { it.connectUrl?.takeIf { u -> u.startsWith("https://") } }
                        if (url != null) {
                            runCatching { uri.openUri(url) }
                            note = opened
                        }
                        // While the page is open: a few looks at whether the sign-in finished.
                        repeat(20) {
                            delay(3000)
                            val status = (a.operationStatus(op.value.opId) as? PortalRpc.Ok)?.value ?: return@repeat
                            if (status.settled || status.targets.all { it.state == "connected" }) {
                                note = if (status.targets.any { it.state == "connected" }) connected else status.targets.firstNotNullOfOrNull { it.detail }
                                reads++
                                return@launch
                            }
                        }
                    }
                    is PortalRpc.Refused -> note = op.message
                    PortalRpc.Unsupported, PortalRpc.NotConnected -> Unit
                }
            }
        },
        onRename = { account ->
            forms.open(
                AdminForm(
                    title = renameTitle,
                    message = null,
                    fields = listOf(AdminField(key = "alias", label = aliasLabel, initial = account.alias.orEmpty(), required = true)),
                    confirm = save,
                ) { values ->
                    scope.launch {
                        val alias = values["alias"].orEmpty().trim().lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').take(32)
                        when (val done = api?.rename(account.connectionId, alias)) {
                            is PortalRpc.Refused -> note = done.message
                            else -> reads++
                        }
                    }
                },
            )
        },
        onRemove = { account ->
            confirm.ask(AdminAsk(removeTitle, removeDetail.replace("%1\$s", account.alias ?: account.label), removeTitle, destructive = true) {
                scope.launch {
                    when (val done = api?.remove(account.connectionId)) {
                        is PortalRpc.Refused -> note = done.message
                        else -> reads++
                    }
                }
            })
        },
        onTools = { slug -> toolsOf = if (toolsOf == slug) null else slug },
        onToolSwitch = { slug, tool, on ->
            val policy = (load as? ConnectorsLoad.Ready)?.data?.policy ?: return@PortalConnectorsView
            val off = policy.disabledTools[slug].orEmpty().toMutableSet().apply { if (on) remove(tool) else add(tool) }
            scope.launch {
                when (val done = api?.setDisabledTools(slug, off.toList(), policy.revision)) {
                    is PortalRpc.Refused -> note = done.message
                    else -> reads++
                }
            }
        },
    )
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form) { forms.dismiss() }
}

private suspend fun readConnectors(api: PortalGatewayApi): ConnectorsLoad {
    val catalog = api.catalog()
    when (catalog) {
        PortalRpc.Unsupported -> return ConnectorsLoad.Unsupported
        is PortalRpc.Refused -> return ConnectorsLoad.Refused(catalog.reason, catalog.message)
        PortalRpc.NotConnected -> return ConnectorsLoad.Refused(null, "")
        is PortalRpc.Ok -> Unit
    }
    return ConnectorsLoad.Ready(
        ConnectorsData(
            catalog = catalog.value,
            accounts = (api.accounts() as? PortalRpc.Ok)?.value.orEmpty(),
            rows = (api.connectors() as? PortalRpc.Ok)?.value.orEmpty(),
            policy = (api.policy() as? PortalRpc.Ok)?.value,
        ),
    )
}

/** The page as drawn, apart from its reads. */
@Composable
internal fun PortalConnectorsView(
    load: ConnectorsLoad,
    note: String?,
    toolsOf: String?,
    tools: List<ConnectorTool>?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onConnect: (String) -> Unit,
    onRename: (ConnectorAccount) -> Unit,
    onRemove: (ConnectorAccount) -> Unit,
    onTools: (String) -> Unit,
    onToolSwitch: (slug: String, tool: String, on: Boolean) -> Unit,
) {
    AdminScaffold(stringResource(Res.string.pt4_connectors), onBack, loading = load is ConnectorsLoad.Loading, onRefresh = onRefresh) {
        AdminHint(stringResource(Res.string.pt4_conn_intro))
        note?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][accentText], modifier = Modifier.padding(horizontal = 14.dp)) }
        when (load) {
            ConnectorsLoad.Loading -> Unit
            ConnectorsLoad.Unsupported -> AdminHint(stringResource(Res.string.pt4_conn_unsupported))
            is ConnectorsLoad.Refused -> AdminHint(
                if (load.reason == "NEEDS_NOUS_AUTH") stringResource(Res.string.pt4_conn_needs_sign_in) else load.message.ifBlank { stringResource(Res.string.pt4_not_connected) },
            )
            is ConnectorsLoad.Ready -> ConnectorsBody(load.data, toolsOf, tools, onConnect, onRename, onRemove, onTools, onToolSwitch)
        }
    }
}

@Composable
private fun ConnectorsBody(
    data: ConnectorsData,
    toolsOf: String?,
    tools: List<ConnectorTool>?,
    onConnect: (String) -> Unit,
    onRename: (ConnectorAccount) -> Unit,
    onRemove: (ConnectorAccount) -> Unit,
    onTools: (String) -> Unit,
    onToolSwitch: (String, String, Boolean) -> Unit,
) {
    if (data.accounts.isNotEmpty()) {
        Section(stringResource(Res.string.pt4_conn_accounts)) {
            data.accounts.forEachIndexed { i, account ->
                if (i > 0) Divider()
                val app = data.catalog.firstOrNull { it.slug == account.connector }?.name ?: account.connector
                AdminItemRow(
                    title = account.alias ?: account.label.ifBlank { app },
                    detail = listOf(app, account.status.lowercase()).joinToString(" · "),
                    icon = Lucide.PlugZap,
                    extra = account.statusReason,
                ) {
                    IconButton(Lucide.Pencil, contentDescription = stringResource(Res.string.pt4_conn_rename), onClick = { onRename(account) })
                    IconButton(Lucide.Unplug, contentDescription = stringResource(Res.string.pt4_conn_remove), onClick = { onRemove(account) })
                }
            }
        }
    }
    Section(stringResource(Res.string.pt4_conn_catalog)) {
        if (data.catalog.isEmpty()) AdminValueRow(stringResource(Res.string.pt4_conn_catalog), stringResource(Res.string.pt4_conn_none))
        data.catalog.forEachIndexed { i, app ->
            if (i > 0) Divider()
            val row = data.rows.firstOrNull { it.connector == app.slug }
            val linked = row?.connected == true || data.accounts.any { it.connector == app.slug }
            AdminItemRow(
                title = app.name.ifBlank { app.slug },
                detail = app.description.takeIf { it.isNotBlank() },
                icon = Lucide.Plug,
                extra = if (linked) stringResource(Res.string.pt4_conn_linked) else app.category.takeIf { it.isNotBlank() },
                extraColor = if (linked) Theme[colors][success] else null,
            ) {
                if (linked) Button(stringResource(Res.string.pt4_conn_tools), onClick = { onTools(app.slug) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(
                    stringResource(if (linked) Res.string.pt4_conn_add_account else Res.string.pt4_cloud_connect),
                    onClick = { onConnect(app.slug) },
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                )
                PillEnd()
            }
            if (toolsOf == app.slug) ToolSwitches(app.slug, tools, data.policy, onToolSwitch)
        }
    }
}

@Composable
private fun ToolSwitches(slug: String, tools: List<ConnectorTool>?, policy: ConnectorPolicy?, onSwitch: (String, String, Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        when {
            tools == null -> Spinner(Modifier.padding(14.dp))
            tools.isEmpty() -> AdminHint(stringResource(Res.string.pt4_conn_no_tools))
            else -> {
                // Switches only where the policy lists what is off; an org's allow-list is read-only here.
                val editable = policy != null && (policy.mode == "deny" || policy.mode == "unrestricted")
                if (!editable) AdminHint(stringResource(Res.string.pt4_conn_policy_locked))
                val off = policy?.disabledTools?.get(slug).orEmpty()
                tools.forEach { tool ->
                    SwitchRow(
                        tool.name.ifBlank { tool.slug },
                        tool.description.takeIf { it.isNotBlank() },
                        checked = tool.slug !in off,
                        onCheckedChange = { on -> onSwitch(slug, tool.slug, on) },
                        enabled = editable,
                    )
                }
            }
        }
    }
}

/** The row's own right inset after a pill button (AdminItemRow leaves 4 dp, sized for icon buttons). */
@Composable
internal fun androidx.compose.foundation.layout.RowScope.PillEnd() {
    androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
}
