package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Webhook
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.CliExecApi
import dev.hermeskotlin.core.admin.WebhookDraft
import dev.hermeskotlin.core.admin.WebhookList
import dev.hermeskotlin.core.admin.WebhookSubscription
import dev.hermeskotlin.core.admin.WebhooksApi
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class WebhooksUiState(
    val list: WebhookList? = null,
    val loading: Boolean = false,
    val loadError: AdminNotice? = null,
    /** A secret the gateway just made (on create or rotate), shown once with the route it signs. */
    val freshSecret: Pair<String, String>? = null,
    /** What the last test post got back: the route and the gateway's log of it. */
    val testOutput: Pair<String, String>? = null,
)

/** The webhook platform and its subscriptions; test posts go through `hermes webhook test` on the gateway. */
class WebhooksViewModel(private val api: WebhooksApi, private val cli: CliExecApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(WebhooksUiState())
    val state: StateFlow<WebhooksUiState> = _state.asStateFlow()

    override fun reset() {
        _state.value = WebhooksUiState()
    }

    override fun refresh() {
        _state.update { it.copy(loading = true, loadError = null) }
        load({ url, p -> api.list(url, p) }, onError = { e -> _state.update { it.copy(loading = false, loadError = e) } }) { list ->
            _state.update { it.copy(list = list, loading = false) }
        }
    }

    fun enablePlatform() = act("enable", { url, p -> api.enablePlatform(url, p) }) {
        notify(AdminNotice(res = Res.string.gwa3_webhooks_enabled))
        refresh()
    }

    fun create(draft: WebhookDraft) {
        if (!draft.nameValid) {
            notify(AdminNotice(res = Res.string.gwa3_webhooks_name_invalid, error = true))
            return
        }
        act("create", { url, p -> api.create(url, p, draft) }) { sub ->
            _state.update { it.copy(freshSecret = sub.secret?.let { s -> sub.name to s }) }
            notify(AdminNotice(res = Res.string.gwa3_webhooks_created, args = listOf(sub.name)))
            refresh()
        }
    }

    fun setEnabled(sub: WebhookSubscription, enabled: Boolean) = act("toggle:${sub.name}", { url, p -> api.setEnabled(url, p, sub.name, enabled) }) {
        refresh()
    }

    fun delete(sub: WebhookSubscription) = act("delete:${sub.name}", { url, p -> api.delete(url, p, sub.name) }) {
        notify(AdminNotice(res = Res.string.gwa3_webhooks_deleted, args = listOf(sub.name)))
        refresh()
    }

    fun rotate(sub: WebhookSubscription) = act("rotate:${sub.name}", { url, p -> api.rotateSecret(url, p, sub) }) { fresh ->
        _state.update { it.copy(freshSecret = fresh.secret?.let { s -> fresh.name to s }) }
        notify(AdminNotice(res = Res.string.gwa3_webhooks_rotated, args = listOf(sub.name)))
    }

    /** Has the gateway sign and post a test event to [sub]'s own address; [payload] JSON or blank for its default. */
    fun test(sub: WebhookSubscription, payload: String) = actRpc("test:${sub.name}", { url, p -> cli.run(url, p, WebhooksApi.testArgv(sub.name, payload), timeoutSeconds = 30) }) { result ->
        val text = result.hint ?: result.output
        _state.update { it.copy(testOutput = sub.name to text) }
        val status = WebhooksApi.testStatus(result.output)
        notify(
            when {
                result.blocked -> AdminNotice(raw = result.hint, error = true)
                status != null && status in 200..299 -> AdminNotice(res = Res.string.gwa3_webhooks_test_ok, args = listOf(status))
                status != null -> AdminNotice(res = Res.string.gwa3_webhooks_test_status, args = listOf(status), error = true)
                else -> AdminNotice(res = Res.string.gwa3_webhooks_test_failed, error = true)
            },
        )
    }

    fun dismissSecret() = _state.update { it.copy(freshSecret = null) }
}

@Composable
internal fun WebhooksPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit, onSessionExpired: () -> Unit, model: WebhooksViewModel = koinViewModel()) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    AdminSessionExpiry(model, onSessionExpired)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    val forms = rememberAdminForm()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copy: (String) -> Unit = { text -> scope.launch { clipboard.setClipEntry(plainTextClipEntry(text)) } }
    AdminScaffold(stringResource(Res.string.gwa3_webhooks), onBack, subtitle = profile, loading = state.loading, onRefresh = model::refresh) {
        val list = state.list
        val error = state.loadError
        if (list == null) {
            if (error != null) AdminLoadError(error, model::refresh) else AdminLoading()
            return@AdminScaffold
        }
        AdminNoticeLine(notice)
        AdminHint(stringResource(Res.string.gwa3_webhooks_intro))
        state.freshSecret?.let { (name, secret) ->
            Section(stringResource(Res.string.gwa3_webhooks_secret_title, name)) {
                AdminHint(stringResource(Res.string.gwa3_webhooks_secret_once))
                AdminValueRow(stringResource(Res.string.gwa3_webhooks_secret), secret, mono = true)
                AdminButtons {
                    Button(stringResource(Res.string.gwa3_copy), onClick = { copy(secret) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Copy)
                    Button(stringResource(Res.string.gwa3_done), onClick = model::dismissSecret, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                }
            }
        }
        Section(stringResource(Res.string.gwa3_webhooks_platform)) {
            AdminValueRow(
                stringResource(Res.string.gwa3_webhooks_platform),
                if (list.enabled) stringResource(Res.string.gwa3_on) else stringResource(Res.string.gwa3_off),
                valueColor = if (list.enabled) Theme[colors][success] else Theme[colors][warning],
            )
            if (list.baseUrl.isNotBlank()) {
                Divider()
                AdminValueRow(stringResource(Res.string.gwa3_webhooks_base_url), list.baseUrl, mono = true)
            }
            AdminButtons {
                if (!list.enabled) {
                    val enable = stringResource(Res.string.gwa3_webhooks_enable)
                    val ask = AdminAsk(enable, stringResource(Res.string.gwa3_webhooks_enable_detail), enable, run = model::enablePlatform)
                    Button(enable, onClick = { confirm.ask(ask) }, size = ButtonSize.Small, leadingIcon = Lucide.Power, enabled = busy == null, loading = busy == "enable")
                }
                val add = stringResource(Res.string.gwa3_webhooks_add)
                val form = webhookForm(add) { model.create(it) }
                Button(add, onClick = { forms.open(form) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Plus, enabled = busy == null && list.enabled)
            }
        }
        Section(stringResource(Res.string.gwa3_webhooks_subscriptions)) {
            if (list.subscriptions.isEmpty()) AdminHint(stringResource(Res.string.gwa3_webhooks_none))
            list.subscriptions.forEachIndexed { i, sub ->
                if (i > 0) Divider()
                WebhookRow(sub, busy, confirm, forms, model, copy)
            }
        }
        state.testOutput?.let { (name, output) ->
            Section(stringResource(Res.string.gwa3_webhooks_test_output, name)) { AdminOutput(output.lines().takeLast(40)) }
        }
    }
    AdminConfirmDialog(confirm)
    AdminFormDialog(forms.form, forms::dismiss)
}

@Composable
private fun WebhookRow(sub: WebhookSubscription, busy: String?, confirm: AdminConfirmState, forms: AdminFormState, model: WebhooksViewModel, copy: (String) -> Unit) {
    val facts = listOfNotNull(
        sub.deliver.takeIf { it.isNotBlank() }?.let { stringResource(Res.string.gwa3_webhooks_deliver_to, it) },
        sub.signature?.let { stringResource(Res.string.gwa3_webhooks_signed, it) },
        sub.events.takeIf { it.isNotEmpty() }?.joinToString(", "),
    ).joinToString(" · ")
    AdminItemRow(title = sub.name, detail = sub.prompt.ifBlank { sub.description }, icon = Lucide.Webhook, extra = facts) {
        IconButton(Lucide.Copy, contentDescription = stringResource(Res.string.gwa3_webhooks_copy_url, sub.name), onClick = { copy(sub.url) })
    }
    val turnOn = AdminAsk(stringResource(Res.string.gwa3_webhooks_turn_on), stringResource(Res.string.gwa3_webhooks_turn_on_detail, sub.name), stringResource(Res.string.gwa3_webhooks_turn_on)) { model.setEnabled(sub, true) }
    val turnOff = AdminAsk(stringResource(Res.string.gwa3_webhooks_turn_off), stringResource(Res.string.gwa3_webhooks_turn_off_detail, sub.name), stringResource(Res.string.gwa3_webhooks_turn_off), destructive = true) { model.setEnabled(sub, false) }
    SwitchRow(
        stringResource(Res.string.gwa3_webhooks_active),
        sub.url,
        checked = sub.enabled,
        onCheckedChange = { on -> confirm.ask(if (on) turnOn else turnOff) },
        enabled = busy == null,
    )
    AdminButtons {
        val test = stringResource(Res.string.gwa3_webhooks_test)
        val testForm = AdminForm(
            title = test,
            message = stringResource(Res.string.gwa3_webhooks_test_detail, sub.name),
            fields = listOf(AdminField("payload", stringResource(Res.string.gwa3_webhooks_payload), placeholder = "{\"test\": true}", required = false, multiline = true)),
            confirm = test,
        ) { values -> model.test(sub, values["payload"].orEmpty()) }
        Button(test, onClick = { forms.open(testForm) }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Send, enabled = busy == null && sub.enabled, loading = busy == "test:${sub.name}")
        val rotate = stringResource(Res.string.gwa3_webhooks_rotate)
        val rotateAsk = AdminAsk(rotate, stringResource(Res.string.gwa3_webhooks_rotate_detail, sub.name), rotate, destructive = true) { model.rotate(sub) }
        Button(rotate, onClick = { confirm.ask(rotateAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.KeyRound, enabled = busy == null, loading = busy == "rotate:${sub.name}")
        val delete = stringResource(Res.string.gwa3_delete)
        val deleteAsk = AdminAsk(stringResource(Res.string.gwa3_webhooks_delete_title, sub.name), stringResource(Res.string.gwa3_webhooks_delete_detail, sub.name), delete, destructive = true) { model.delete(sub) }
        Button(delete, onClick = { confirm.ask(deleteAsk) }, size = ButtonSize.Small, variant = ButtonVariant.Danger, leadingIcon = Lucide.Trash2, enabled = busy == null, loading = busy == "delete:${sub.name}")
    }
}

/** The create form: the button that sends it is the confirmation. */
@Composable
private fun webhookForm(title: String, onCreate: (WebhookDraft) -> Unit): AdminForm {
    val none = stringResource(Res.string.gwa3_webhooks_signature_default)
    return AdminForm(
        title = title,
        message = stringResource(Res.string.gwa3_webhooks_add_detail),
        fields = listOf(
            AdminField("name", stringResource(Res.string.gwa3_webhooks_name), placeholder = "github-push", supporting = stringResource(Res.string.gwa3_webhooks_name_hint)),
            AdminField("prompt", stringResource(Res.string.gwa3_webhooks_prompt), placeholder = stringResource(Res.string.gwa3_webhooks_prompt_hint), required = false, multiline = true),
            AdminField("skills", stringResource(Res.string.gwa3_webhooks_skills), required = false, supporting = stringResource(Res.string.gwa3_comma_separated)),
            AdminField("events", stringResource(Res.string.gwa3_webhooks_events), placeholder = "push, pull_request", required = false, supporting = stringResource(Res.string.gwa3_comma_separated)),
            AdminField("deliver", stringResource(Res.string.gwa3_webhooks_deliver), initial = "log", supporting = stringResource(Res.string.gwa3_webhooks_deliver_hint)),
            AdminField("signature", stringResource(Res.string.gwa3_webhooks_signature), options = listOf(none) + WebhooksApi.SIGNATURES, initial = none),
        ),
        confirm = stringResource(Res.string.gwa3_webhooks_create),
    ) { v ->
        onCreate(
            WebhookDraft(
                name = v["name"].orEmpty(),
                prompt = v["prompt"].orEmpty(),
                skills = v["skills"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
                events = v["events"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
                deliver = v["deliver"].orEmpty(),
                signature = v["signature"]?.takeIf { it in WebhooksApi.SIGNATURES },
            ),
        )
    }
}
