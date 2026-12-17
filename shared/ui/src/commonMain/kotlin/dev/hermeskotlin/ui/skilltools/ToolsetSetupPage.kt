package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Wrench
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.capabilities.Toolset
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.skilltools.ToolsetProvider
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The words of the setup page's questions, read once in composition for its click handlers. */
private class SetupWords(
    val use: String, val useAsk: St3Words, val clear: String, val clearAsk: St3Words, val post: String, val postConfirm: String,
    val postAsk: St3Words, val model: String, val modelAsk: St3Words, val keysTitle: St3Words, val keysDetail: String, val save: String,
)

@Composable
private fun rememberSetupWords() = SetupWords(
    use = stringResource(Res.string.st3_setup_use),
    useAsk = st3Words(Res.string.st3_setup_use_ask, 2),
    clear = stringResource(Res.string.st3_setup_clear),
    clearAsk = st3Words(Res.string.st3_setup_clear_ask, 1),
    post = stringResource(Res.string.st3_setup_post),
    postConfirm = stringResource(Res.string.st3_setup_post_confirm),
    postAsk = st3Words(Res.string.st3_setup_post_ask, 2),
    model = stringResource(Res.string.st3_setup_model),
    modelAsk = st3Words(Res.string.st3_setup_model_ask, 2),
    keysTitle = st3Words(Res.string.st3_setup_keys_title, 1),
    keysDetail = stringResource(Res.string.st3_setup_keys_detail),
    save = stringResource(Res.string.st3_setup_keys_save),
)

/**
 * A toolset's setup: its providers to pick from, the keys each needs (typed once, sent to the gateway's own key store,
 * never shown again), the model, and its install step with the log while it runs.
 */
@Composable
internal fun ToolsetSetupPage(gateway: SavedGateway, profile: String?, toolset: Toolset, onBack: () -> Unit, onChanged: () -> Unit) {
    val model: ToolsetSetupViewModel = koinViewModel(key = "st3-toolset-${profile ?: "default"}")
    LaunchedEffect(gateway, profile, toolset.name) {
        model.onChanged = onChanged
        model.bind(gateway.gatewayUrl, profile)
        model.open(toolset)
    }
    DisposableEffect(model) { onDispose { model.unbind() } }
    AdminSessionExpiry(model, onBack)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val words = rememberSetupWords()
    AdminScaffold(stringResource(Res.string.st3_setup_title, toolset.label), onBack, subtitle = profile, loading = state.config == null && state.loadError == null, onRefresh = model::refresh) {
        AdminHint(stringResource(Res.string.st3_setup_intro))
        AdminNoticeLine(notice)
        val config = state.config
        if (config == null) {
            state.loadError?.let { AdminLoadError(it, model::refresh) }
            return@AdminScaffold
        }
        if (!config.hasCategory || config.providers.isEmpty()) {
            AdminHint(stringResource(Res.string.st3_setup_nothing))
            return@AdminScaffold
        }
        Section(stringResource(Res.string.st3_setup_providers)) {
            config.providers.forEachIndexed { i, provider ->
                if (i > 0) Divider()
                ProviderRow(
                    provider,
                    active = provider.name == config.activeProvider,
                    busy = busy,
                    postRunning = state.postSetup?.running == true,
                    onUse = { confirm.ask(AdminAsk(words.use, words.useAsk.of(toolset.label, provider.name), words.use) { model.selectProvider(provider.name) }) },
                    onKeys = {
                        forms.open(
                            AdminForm(
                                title = words.keysTitle.of("${toolset.label} · ${provider.name}"),
                                message = words.keysDetail,
                                fields = provider.envVars.map { k -> AdminField(k.key, k.prompt.ifBlank { k.key }, password = true, required = false, supporting = k.url) },
                                confirm = words.save,
                            ) { values -> model.saveKeys(values) },
                        )
                    },
                    onClear = { key -> confirm.ask(AdminAsk(words.clear, words.clearAsk.of(key), words.clear, destructive = true) { model.clearKey(key) }) },
                    onPostSetup = { key -> confirm.ask(AdminAsk(words.post, words.postAsk.of(provider.name, key), words.postConfirm) { model.runPostSetup(key) }) },
                )
            }
        }
        state.postSetup?.let { run ->
            Section(stringResource(if (run.running) Res.string.st3_setup_post_running else Res.string.st3_setup_post_log)) { AdminOutput(run.lines.ifEmpty { listOf("…") }) }
        }
        state.models?.let { models ->
            Section(words.model) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (m in models.models) {
                            val label = m.display.ifBlank { m.id }
                            Chip(label, selected = m.id == models.current, onClick = {
                                if (m.id != models.current) confirm.ask(AdminAsk(words.model, words.modelAsk.of(toolset.label, label), words.use) { model.selectModel(m.id) })
                            })
                        }
                    }
                    models.models.firstOrNull { it.id == models.current }?.let { m ->
                        Text(listOf(m.speed, m.strengths, m.price).filter { it.isNotBlank() }.joinToString(" · "), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
                    }
                }
            }
        }
    }
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form, forms::dismiss)
}

@Composable
private fun ProviderRow(
    provider: ToolsetProvider,
    active: Boolean,
    busy: String?,
    postRunning: Boolean,
    onUse: () -> Unit,
    onKeys: () -> Unit,
    onClear: (String) -> Unit,
    onPostSetup: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        val keys = provider.envVars
        val facts = listOfNotNull(
            stringResource(Res.string.st3_setup_in_use).takeIf { active },
            provider.badge.ifBlank { null },
            provider.tag.ifBlank { null },
            when (provider.status) {
                "ready" -> stringResource(Res.string.st3_setup_ready)
                "" -> null
                else -> stringResource(Res.string.st3_setup_not_ready, provider.status.replace('_', ' '))
            },
        ).joinToString(" · ")
        AdminItemRow(title = provider.name, detail = facts, icon = if (active) Lucide.Wrench else null)
        for (key in keys) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(key.key, style = Theme[typography][code], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(if (key.isSet) Res.string.st3_setup_key_set else Res.string.st3_setup_key_unset) + (key.url?.let { " · $it" } ?: ""),
                        style = Theme[typography][bodySmall],
                        color = if (key.isSet) Theme[colors][success] else Theme[colors][textTertiary],
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (key.isSet) IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.st3_setup_clear_named, key.key), onClick = { onClear(key.key) }, enabled = busy == null)
            }
        }
        AdminButtons {
            if (!active) Button(stringResource(Res.string.st3_setup_use), onClick = onUse, size = ButtonSize.Small, enabled = busy == null, loading = busy == "provider")
            if (keys.isNotEmpty()) Button(stringResource(Res.string.st3_setup_keys), onClick = onKeys, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.KeyRound, enabled = busy == null, loading = busy == "keys")
            provider.postSetup?.takeIf { it.isNotBlank() }?.let { key ->
                Button(stringResource(Res.string.st3_setup_post), onClick = { onPostSetup(key) }, size = ButtonSize.Small, variant = ButtonVariant.Outline, enabled = busy == null && !postRunning, loading = postRunning)
            }
        }
    }
}


/** A toolset row's Set up: in the accent when the toolset still needs it. */
@Composable
fun ToolsetSetupButton(label: String, needsSetup: Boolean, onClick: () -> Unit) {
    IconButton(
        Lucide.Wrench,
        contentDescription = stringResource(Res.string.st3_setup_open, label),
        onClick = onClick,
        tint = if (needsSetup) Theme[colors][accent] else Theme[colors][textTertiary],
    )
}
