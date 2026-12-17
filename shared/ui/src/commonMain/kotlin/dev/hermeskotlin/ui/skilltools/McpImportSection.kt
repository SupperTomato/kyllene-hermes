package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.skilltools.McpImport
import dev.hermeskotlin.core.skilltools.McpImportEntry
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The MCP page's Paste from a README: the pasted text read into servers, each shown with exactly what it will run on
 * the gateway's computer (the command, its arguments and environment, or the URL) before Add, which asks again.
 */
@Composable
fun McpImportSection(gateway: GatewayUrl, profile: String?, onAdded: () -> Unit) {
    val model: McpImportViewModel = koinViewModel(key = "st3-mcp-import-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) {
        model.onAdded = onAdded
        model.bind(gateway, profile)
    }
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    var open by remember { mutableStateOf(false) }
    val text = remember { TextFieldState() }
    var parsed by remember { mutableStateOf<List<McpImportEntry>?>(null) }
    val names = remember { mutableStateMapOf<Int, String>() }
    val addTitle = stringResource(Res.string.st3_import_add)
    val addAsk = st3Words(Res.string.st3_import_add_ask, 1)
    Section(stringResource(Res.string.st3_import_mcp_title)) {
        if (!open) {
            dev.hermeskotlin.ui.settings.ActionRow(stringResource(Res.string.st3_import_mcp_open), Lucide.ClipboardPaste) { open = true }
        } else {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AdminHint(stringResource(Res.string.st3_import_mcp_hint))
                TextField(text, label = stringResource(Res.string.st3_import_mcp_paste), placeholder = "npx -y @modelcontextprotocol/server-filesystem ~/notes", singleLine = false, maxLines = 10)
                parsed?.let { list ->
                    if (list.isEmpty()) Text(stringResource(Res.string.st3_import_mcp_nothing), style = Theme[typography][bodySmall], color = Theme[colors][danger])
                    else Text(pluralStringResource(Res.plurals.st3_import_mcp_found, list.size, list.size), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
                }
            }
            parsed?.forEachIndexed { i, entry ->
                Divider()
                ImportEntryCard(entry, names[i] ?: entry.name) { names[i] = it }
            }
            AdminNoticeLine(notice)
            AdminButtons {
                Button(stringResource(Res.string.common_cancel), onClick = {
                    open = false
                    parsed = null
                    names.clear()
                }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.st3_import_mcp_read), onClick = {
                    names.clear()
                    parsed = McpImport.parse(text.text.toString())
                }, size = ButtonSize.Small, variant = ButtonVariant.Secondary)
                val list = parsed.orEmpty()
                if (list.isNotEmpty()) {
                    Button(addTitle, onClick = {
                        val chosen = list.mapIndexed { i, e -> (names[i]?.trim()?.ifEmpty { null } ?: e.name) to e }
                        confirm.ask(AdminAsk(addTitle, addAsk.of(chosen.joinToString("\n\n") { (n, e) -> describe(n, e) }), addTitle) {
                            model.add(chosen)
                            parsed = null
                            names.clear()
                            open = false
                        })
                    }, size = ButtonSize.Small, loading = busy == "import", enabled = busy == null && list.isNotEmpty())
                }
            }
        }
        if (!open) AdminNoticeLine(notice)
    }
    AdminConfirmDialog(confirm)
}

/** What a server will run, in plain words for the confirm dialog. */
internal fun describe(name: String, e: McpImportEntry): String = buildString {
    append(name).append(": ")
    if (e.url != null) {
        append(e.url)
        if (e.bearerToken != null) append(" (Authorization: Bearer …)")
    } else {
        append(listOfNotNull(e.command).plus(e.args).joinToString(" ") { if (it.any(Char::isWhitespace)) "\"$it\"" else it })
        if (e.env.isNotEmpty()) append("\n").append(e.env.entries.joinToString("\n") { (k, v) -> "$k=$v" })
    }
}

@Composable
private fun ImportEntryCard(entry: McpImportEntry, name: String, onRename: (String) -> Unit) {
    val field = remember(entry) { TextFieldState(name) }
    LaunchedEffect(field) { androidx.compose.runtime.snapshotFlow { field.text.toString() }.collect(onRename) }
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextField(field, label = stringResource(Res.string.gwadmin_field_name))
        val remote = entry.url
        if (remote != null) {
            Field(stringResource(Res.string.st3_import_url), remote)
            if (entry.bearerToken != null) Field(stringResource(Res.string.st3_import_auth), "Authorization: Bearer ••••")
        } else {
            Field(stringResource(Res.string.st3_import_command), entry.command.orEmpty())
            if (entry.args.isNotEmpty()) Field(stringResource(Res.string.st3_import_args), entry.args.joinToString("\n"))
            if (entry.env.isNotEmpty()) Field(stringResource(Res.string.st3_import_env), entry.env.entries.joinToString("\n") { (k, v) -> "$k=$v" })
            Text(stringResource(Res.string.st3_import_runs_on_gateway), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        }
        if (entry.dropped.isNotEmpty()) {
            Text(stringResource(Res.string.st3_import_dropped, entry.dropped.joinToString(", ")), style = Theme[typography][bodySmall], color = Theme[colors][danger])
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column {
        Text(label, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        Text(value, style = Theme[typography][code], color = Theme[colors][text])
    }
}

/** Above a server's tool switches: whether they're saved as "all but these" (exclude) or "only these" (include). */
@Composable
fun McpFilterModeRow(asInclude: Boolean, onChange: (Boolean) -> Unit) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(Res.string.st3_filter_exclude), selected = !asInclude, onClick = { onChange(false) })
            Chip(stringResource(Res.string.st3_filter_include), selected = asInclude, onClick = { onChange(true) })
        }
        Text(
            stringResource(if (asInclude) Res.string.st3_filter_include_hint else Res.string.st3_filter_exclude_hint),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
        )
    }
}
