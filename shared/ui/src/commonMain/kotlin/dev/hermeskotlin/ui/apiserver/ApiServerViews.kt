package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.X
import dev.hermeskotlin.designsystem.components.DecisionButtons
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CalendarClock
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessagesSquare
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.SquarePen
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.Zap
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.apiserver.ApiServerApproval
import dev.hermeskotlin.core.apiserver.ApiServerChatState
import dev.hermeskotlin.core.apiserver.ApiServerEntry
import dev.hermeskotlin.core.apiserver.ApiServerJob
import dev.hermeskotlin.core.apiserver.ApiServerJobAction
import dev.hermeskotlin.core.apiserver.ApiServerLine
import dev.hermeskotlin.core.apiserver.ApiServerProbe
import dev.hermeskotlin.core.apiserver.ApiServerSession
import dev.hermeskotlin.core.apiserver.ApiServerTransport
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.IconButton
import dev.hermeskotlin.designsystem.components.MarkdownText
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.designsystem.components.Spinner
import dev.hermeskotlin.designsystem.components.Surface
import dev.hermeskotlin.designsystem.components.TextField
import dev.hermeskotlin.designsystem.components.skyBackground
import dev.hermeskotlin.designsystem.danger
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.onUserBubble
import dev.hermeskotlin.designsystem.radii
import dev.hermeskotlin.designsystem.radiusLarge
import dev.hermeskotlin.designsystem.radiusMedium
import dev.hermeskotlin.designsystem.stroke
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.designsystem.userBubble
import dev.hermeskotlin.designsystem.userBubbleStroke
import dev.hermeskotlin.designsystem.warning
import dev.hermeskotlin.designsystem.well
import dev.hermeskotlin.ui.connect.LunaOnbTint
import dev.hermeskotlin.ui.connect.LunaOnboardingDivider
import dev.hermeskotlin.ui.connect.LunaOnboardingGroup
import dev.hermeskotlin.ui.connect.LunaOnboardingNotice
import dev.hermeskotlin.ui.connect.LunaOnboardingOpened
import dev.hermeskotlin.ui.connect.LunaOnboardingRow
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.LunaPageBar
import org.jetbrains.compose.resources.stringResource

/*
 * endpoints4: the API server's views, drawn from plain state so previews and snapshots need no server: the section
 * on the connect page, and the server's own page (Chat, Chats, Jobs, About).
 */

/** The "Hermes API server" card on the connect page: the servers added, then the form to add one. */
@Composable
internal fun ApiServerConnectView(
    entries: List<ApiServerEntry>,
    address: TextFieldState,
    key: TextFieldState,
    name: TextFieldState,
    checking: Boolean,
    problem: ApiServerFormProblem?,
    onAdd: () -> Unit,
    onOpen: (ApiServerEntry) -> Unit,
    formOpenAtFirst: Boolean = false,
) {
    LunaOnboardingGroup(stringResource(Res.string.port4_endpoints4_api_group)) {
        for (entry in entries) {
            LunaOnboardingRow(
                Lucide.Server, LunaOnbTint.connect, entry.label,
                detail = entry.url.substringAfter("://").takeIf { entry.name != null },
                detailMono = true,
                onClick = { onOpen(entry) },
            )
            LunaOnboardingDivider()
        }
        var open by rememberSaveable { mutableStateOf(formOpenAtFirst) }
        LaunchedEffect(problem) { if (problem != null) open = true }
        LunaOnboardingRow(
            if (entries.isEmpty()) Lucide.Server else Lucide.Plus, LunaOnbTint.connect,
            stringResource(Res.string.port4_endpoints4_api_add),
            onClick = { open = !open }, expanded = open,
        )
        if (open) LunaOnboardingOpened { ApiServerForm(address, key, name, checking, problem, onAdd) }
    }
}

@Composable
private fun ApiServerForm(
    address: TextFieldState,
    key: TextFieldState,
    name: TextFieldState,
    checking: Boolean,
    problem: ApiServerFormProblem?,
    onAdd: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Hint(stringResource(Res.string.port4_endpoints4_api_add_hint))
        TextField(
            state = address,
            label = stringResource(Res.string.port4_endpoints4_api_address),
            placeholder = "100.64.0.1:8642",
            error = (problem as? ApiServerFormProblem.BadAddress)?.let { stringResource(Res.string.port4_endpoints4_api_bad_address) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        TextField(
            state = key,
            label = stringResource(Res.string.port4_endpoints4_api_key),
            password = true,
            error = (problem as? ApiServerFormProblem.NoKey)?.let { stringResource(Res.string.port4_endpoints4_api_need_key) },
            supportingText = stringResource(if (isDesktop) Res.string.connect_client_secret_detail_desktop else Res.string.connect_client_secret_detail),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
        )
        TextField(
            state = name,
            label = stringResource(Res.string.port4_endpoints4_api_name),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            onKeyboardAction = { onAdd() },
        )
        (problem as? ApiServerFormProblem.Probe)?.let { Text(probeProblemText(it.result), style = Theme[typography][bodySmall], color = Theme[colors][danger]) }
        Button(
            text = stringResource(if (checking) Res.string.port4_endpoints4_api_checking else Res.string.port4_endpoints4_api_check_add),
            onClick = onAdd,
            loading = checking,
            enabled = !checking,
            variant = ButtonVariant.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Why a server can't be used, in the user's terms. */
@Composable
internal fun probeProblemText(result: ApiServerProbe): String = when (result) {
    ApiServerProbe.BadKey -> stringResource(Res.string.port4_endpoints4_api_bad_key)
    is ApiServerProbe.NotApiServer -> result.status?.let { stringResource(Res.string.port4_endpoints4_api_not_api, it.toString()) }
        ?: stringResource(Res.string.port4_endpoints4_api_not_api_plain)
    is ApiServerProbe.Unreachable -> stringResource(Res.string.port4_endpoints4_api_unreachable, result.reason)
    is ApiServerProbe.Ok -> ""
}

/** What the page shows, read from its model or made up for a snapshot. */
internal class ApiServerPageUi(
    val title: String,
    val address: String,
    val probe: ApiServerLoad<ApiServerProbe>,
    val transport: ApiServerTransport?,
    val chat: ApiServerChatState,
    val composer: TextFieldState,
    val sessions: ApiServerLoad<List<ApiServerSession>>,
    val jobs: ApiServerLoad<List<ApiServerJob>>,
    val busyJob: String? = null,
)

/** What the page's controls do. */
internal interface ApiServerPageActions {
    fun back()
    fun retry()
    fun remove()
    fun send()
    fun stop()
    fun answer(choice: String)
    fun newChat()
    fun dismissError()
    fun loadSessions()
    fun openSession(session: ApiServerSession)
    fun loadJobs()
    fun jobAction(job: ApiServerJob, action: ApiServerJobAction)
}

/**
 * One API server's page over the sky: its name and Back, the tabs, and the tab. Until the server answers with its
 * key taken, only what's wrong and Try again. [voice]: gateway voice's controls (ApiServerVoiceUi.kt), or none.
 */
@Composable
internal fun ApiServerPageView(
    ui: ApiServerPageUi,
    actions: ApiServerPageActions,
    tab: ApiServerTab,
    onTab: (ApiServerTab) -> Unit,
    voice: ApiServerVoiceSlots = ApiServerVoiceSlots.None,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().skyBackground().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        // The cover screen with an approval waiting: the tabs step aside so the approval and its choices fit.
        val tabsAside = maxHeight < 420.dp && tab == ApiServerTab.Chat && ui.chat.approval != null
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight()) {
            LunaPageBar(ui.title, onBack = actions::back, onSearch = null)
            when (val probe = ui.probe) {
                ApiServerLoad.Loading -> Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { Spinner() }
                is ApiServerLoad.Failed -> ProblemCard(probe.message, actions)
                is ApiServerLoad.Ready -> if (probe.value !is ApiServerProbe.Ok) {
                    ProblemCard(probeProblemText(probe.value), actions)
                } else {
                    val labels = mapOf(
                        ApiServerTab.Chat to stringResource(Res.string.port4_endpoints4_api_tab_chat),
                        ApiServerTab.Chats to stringResource(Res.string.port4_endpoints4_api_tab_chats),
                        ApiServerTab.Jobs to stringResource(Res.string.port4_endpoints4_api_tab_jobs),
                        ApiServerTab.About to stringResource(Res.string.port4_endpoints4_api_tab_about),
                    )
                    if (!tabsAside) SegmentedControl(
                        options = ApiServerTab.entries,
                        selected = tab,
                        onSelect = onTab,
                        optionLabel = { labels.getValue(it) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (tab) {
                            ApiServerTab.Chat -> ChatTab(ui, actions, voice)
                            ApiServerTab.Chats -> SessionsTab(ui.sessions, actions)
                            ApiServerTab.Jobs -> JobsTab(ui.jobs, ui.busyJob, actions)
                            ApiServerTab.About -> AboutTab(ui, probe.value as ApiServerProbe.Ok, actions, voice)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProblemCard(message: String, actions: ApiServerPageActions) {
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LunaOnboardingNotice(Lucide.ShieldAlert, Theme[colors][warning], message)
        Button(stringResource(Res.string.port4_endpoints4_api_retry), onClick = actions::retry, leadingIcon = Lucide.RefreshCw, modifier = Modifier.fillMaxWidth())
        Button(stringResource(Res.string.port4_endpoints4_api_remove), onClick = actions::remove, variant = ButtonVariant.Ghost, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun ChatTab(ui: ApiServerPageUi, actions: ApiServerPageActions, voice: ApiServerVoiceSlots) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val chat = ui.chat
    // The cover screen: the approval drops its description and keeps the command to two lines.
    val compact = maxHeight < 420.dp
    Column(Modifier.fillMaxSize()) {
        val list = rememberLazyListState()
        // Follows the reply as it's written: to the end of the last line, however tall it is. A request, as
        // ChatScreen does, so the list moves at its next layout rather than being measured from the effect's thread.
        LaunchedEffect(chat.lines.size, chat.lines.lastOrNull()?.text?.length) {
            if (chat.lines.isNotEmpty()) list.requestScrollToItem(chat.lines.size - 1, 1_000_000)
        }
        // A short screen with an approval waiting gives the approval the room the chat had, so its choices and the
        // message field both keep their size.
        val approvalOnly = compact && chat.approval != null
        if (!approvalOnly) LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (chat.lines.isEmpty()) item("empty") {
                Text(
                    stringResource(Res.string.port4_endpoints4_api_empty_chat, ui.address),
                    style = Theme[typography][body],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
                )
            }
            items(chat.lines, key = { it.id }) { line -> ChatLine(line, voice) }
        }
        // Pinned over the message field, so its choices stay in view however short the screen (the cover screen).
        chat.approval?.let { approval ->
            if (approvalOnly) {
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { ApprovalCard(approval, actions, compact) }
            } else {
                ApprovalCard(approval, actions, compact)
            }
        }
        val activity = chat.status ?: chat.thinking?.let { stringResource(Res.string.port4_endpoints4_api_thinking) }
        if (chat.busy && activity != null) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner()
                Text(activity, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        chat.error?.let { error ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(error, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.weight(1f))
                Button(stringResource(Res.string.port4_endpoints4_api_dismiss), onClick = actions::dismissError, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            }
        }
        Composer(ui, actions, voice)
    }
}

@Composable
private fun ChatLine(line: ApiServerLine, voice: ApiServerVoiceSlots) {
    if (line.role == ApiServerLine.Role.User) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            val shape = RoundedCornerShape(Theme[radii][radiusLarge])
            Box(
                Modifier
                    .widthIn(max = 320.dp)
                    .background(Theme[colors][userBubble], shape)
                    .border(1.dp, Theme[colors][userBubbleStroke], shape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(line.text, style = Theme[typography][body], color = Theme[colors][onUserBubble])
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (line.tools.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                UnstyledIcon(Lucide.Wrench, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
                Text(
                    stringResource(Res.string.port4_endpoints4_api_ran_tools, line.tools.distinct().joinToString()),
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textTertiary],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (line.text.isNotEmpty()) MarkdownText(line.text, streaming = line.streaming)
        if (line.cut) Text(stringResource(Res.string.port4_endpoints4_api_cut), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        if (!line.streaming && line.text.isNotEmpty()) voice.replyActions(line.text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApprovalCard(approval: ApiServerApproval, actions: ApiServerPageActions, compact: Boolean) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                dev.hermeskotlin.designsystem.components.TintedIcon(Lucide.ShieldAlert, LunaOnbTint.key)
                Text(stringResource(Res.string.port4_endpoints4_api_approval_title), style = Theme[typography][body], color = Theme[colors][textColor])
            }
            if (approval.description.isNotBlank() && !compact) Hint(approval.description)
            if (approval.command.isNotBlank()) {
                val shape = RoundedCornerShape(Theme[radii][radiusMedium])
                Text(
                    approval.command,
                    style = Theme[typography][code],
                    color = Theme[colors][textColor],
                    maxLines = if (compact) 2 else 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().background(Theme[colors][well], shape).border(1.dp, Theme[colors][stroke], shape).padding(10.dp),
                )
            }
            // The other approval cards' pair: Deny first and Allow once, equal and side by side (DecisionButtons).
            // Wider allowances follow as quieter text actions, so none is as easy to reach as a one-off yes.
            val safe = "deny".takeIf { it in approval.choices }
            val first = listOf("once", "session", "always").firstOrNull { it in approval.choices }
            val rest = approval.choices.filter { it != safe && it != first }
            if (safe != null && first != null) {
                DecisionButtons(
                    safe = choiceLabel(safe),
                    onSafe = { actions.answer(safe) },
                    confirm = choiceLabel(first),
                    onConfirm = { actions.answer(first) },
                    safeIcon = Lucide.X,
                    confirmIcon = Lucide.Check,
                )
            }
            val loose = if (safe != null && first != null) rest else approval.choices.sortedBy { if (it == "deny") 0 else 1 }
            if (loose.isNotEmpty()) {
                val paired = safe != null && first != null
                // Text actions line their words up with the card's edge (a ghost pill's own inset pulled back).
                FlowRow(
                    if (paired) Modifier.offset(x = -ButtonSize.Small.horizontalPadding) else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    for (choice in loose) {
                        Button(
                            text = choiceLabel(choice),
                            onClick = { actions.answer(choice) },
                            // Beside the pair they step back; without one, every answer weighs the same.
                            variant = if (safe != null && first != null) ButtonVariant.Ghost else ButtonVariant.Tonal,
                            size = ButtonSize.Small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun choiceLabel(choice: String): String = when (choice) {
    "once" -> stringResource(Res.string.port4_endpoints4_api_choice_once)
    "session" -> stringResource(Res.string.port4_endpoints4_api_choice_session)
    "always" -> stringResource(Res.string.port4_endpoints4_api_choice_always)
    "deny" -> stringResource(Res.string.port4_endpoints4_api_choice_deny)
    else -> choice
}

@Composable
private fun Composer(ui: ApiServerPageUi, actions: ApiServerPageActions, voice: ApiServerVoiceSlots) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Lucide.SquarePen, contentDescription = stringResource(Res.string.port4_endpoints4_api_new_chat), onClick = actions::newChat, enabled = !ui.chat.busy)
        TextField(
            state = ui.composer,
            placeholder = stringResource(Res.string.port4_endpoints4_api_message),
            singleLine = false,
            maxLines = 5,
            keyboardOptions = KeyboardOptions(imeAction = if (isDesktop) ImeAction.Send else ImeAction.Default),
            onKeyboardAction = { if (isDesktop) actions.send() },
            modifier = Modifier.weight(1f),
        )
        voice.composerAction()
        if (ui.chat.busy) {
            IconButton(Lucide.Square, contentDescription = stringResource(Res.string.port4_endpoints4_api_stop), onClick = actions::stop, tint = Theme[colors][onAccent], containerColor = Theme[colors][accent])
        } else {
            IconButton(Lucide.Send, contentDescription = stringResource(Res.string.port4_endpoints4_api_send), onClick = actions::send, tint = Theme[colors][onAccent], containerColor = Theme[colors][accent])
        }
    }
}

@Composable
private fun SessionsTab(sessions: ApiServerLoad<List<ApiServerSession>>, actions: ApiServerPageActions) {
    LaunchedEffect(Unit) { if (sessions !is ApiServerLoad.Ready) actions.loadSessions() }
    ListTab(sessions, Res.string.port4_endpoints4_api_chats_empty, Res.string.port4_endpoints4_api_chats_failed, actions::loadSessions) { list ->
        LunaOnboardingGroup(null) {
            list.forEachIndexed { i, session ->
                if (i > 0) LunaOnboardingDivider()
                LunaOnboardingRow(
                    Lucide.MessagesSquare, LunaOnbTint.chat,
                    session.title ?: session.preview ?: session.id,
                    detail = (session.preview.takeIf { session.title != null })?.take(120)
                        ?: session.messageCount?.let { stringResource(Res.string.port4_endpoints4_api_messages, it) },
                    onClick = { actions.openSession(session) },
                )
            }
        }
    }
}

@Composable
private fun JobsTab(jobs: ApiServerLoad<List<ApiServerJob>>, busy: String?, actions: ApiServerPageActions) {
    LaunchedEffect(Unit) { if (jobs !is ApiServerLoad.Ready) actions.loadJobs() }
    ListTab(jobs, Res.string.port4_endpoints4_api_jobs_empty, Res.string.port4_endpoints4_api_jobs_failed, actions::loadJobs) { list ->
        LunaOnboardingGroup(null) {
            list.forEachIndexed { i, job ->
                if (i > 0) LunaOnboardingDivider()
                val when_ = if (!job.enabled) stringResource(Res.string.port4_endpoints4_api_job_paused)
                else job.nextRunAt?.let { stringResource(Res.string.port4_endpoints4_api_job_next, apiServerTime(it)) }
                LunaOnboardingRow(
                    Lucide.CalendarClock, if (job.enabled) LunaOnbTint.key else LunaOnbTint.plain,
                    job.name,
                    detail = listOfNotNull(job.schedule.takeIf { it.isNotBlank() }, when_).joinToString("\n"),
                    trailing = {
                        if (busy == job.id) Spinner() else Row {
                            IconButton(Lucide.Zap, contentDescription = stringResource(Res.string.port4_endpoints4_api_job_run), onClick = { actions.jobAction(job, ApiServerJobAction.Run) }, enabled = busy == null)
                            if (job.enabled) {
                                IconButton(Lucide.Pause, contentDescription = stringResource(Res.string.port4_endpoints4_api_job_pause), onClick = { actions.jobAction(job, ApiServerJobAction.Pause) }, enabled = busy == null)
                            } else {
                                IconButton(Lucide.Play, contentDescription = stringResource(Res.string.port4_endpoints4_api_job_resume), onClick = { actions.jobAction(job, ApiServerJobAction.Resume) }, enabled = busy == null)
                            }
                        }
                    },
                )
            }
        }
    }
}

/** `2026-12-18T09:30:00+00:00` as `2026-12-18 09:30`; anything else as it came. */
internal fun apiServerTime(iso: String): String =
    if (iso.length >= 16 && iso[10] == 'T') iso.substring(0, 10) + " " + iso.substring(11, 16) else iso

@Composable
private fun <T> ListTab(
    load: ApiServerLoad<List<T>>,
    empty: org.jetbrains.compose.resources.StringResource,
    failed: org.jetbrains.compose.resources.StringResource,
    onRefresh: () -> Unit,
    content: @Composable ColumnScope.(List<T>) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (load) {
            ApiServerLoad.Loading -> Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) { Spinner() }
            is ApiServerLoad.Failed -> Hint(stringResource(failed, load.message))
            is ApiServerLoad.Ready -> if (load.value.isEmpty()) Hint(stringResource(empty)) else content(load.value)
        }
        Button(stringResource(Res.string.port4_endpoints4_api_refresh), onClick = onRefresh, variant = ButtonVariant.Ghost, leadingIcon = Lucide.RefreshCw, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun AboutTab(ui: ApiServerPageUi, ok: ApiServerProbe.Ok, actions: ApiServerPageActions, voice: ApiServerVoiceSlots) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LunaOnboardingGroup(null) {
            LunaOnboardingRow(Lucide.Server, LunaOnbTint.connect, ok.version?.let { stringResource(Res.string.port4_endpoints4_api_version, it) } ?: stringResource(Res.string.port4_endpoints4_api_title), detail = ui.address, detailMono = true)
            ok.model?.let {
                LunaOnboardingDivider()
                LunaOnboardingRow(Lucide.Info, LunaOnbTint.plain, stringResource(Res.string.port4_endpoints4_api_model), detail = it, detailMono = true)
            }
            ui.transport?.let {
                LunaOnboardingDivider()
                LunaOnboardingRow(Lucide.MessagesSquare, LunaOnbTint.chat, stringResource(Res.string.port4_endpoints4_api_transport), detail = transportText(it))
            }
        }
        voice.about()
        LunaOnboardingGroup(stringResource(Res.string.port4_endpoints4_api_missing)) {
            Text(
                stringResource(Res.string.port4_endpoints4_api_missing_detail),
                style = Theme[typography][bodySmall],
                color = Theme[colors][textSecondary],
                modifier = Modifier.padding(12.dp),
            )
        }
        Button(stringResource(Res.string.port4_endpoints4_api_remove), onClick = actions::remove, variant = ButtonVariant.Danger, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}

@Composable
private fun transportText(transport: ApiServerTransport): String = stringResource(
    when (transport) {
        ApiServerTransport.Runs -> Res.string.port4_endpoints4_api_transport_runs
        ApiServerTransport.Responses -> Res.string.port4_endpoints4_api_transport_responses
        ApiServerTransport.ChatCompletions -> Res.string.port4_endpoints4_api_transport_completions
    },
)

@Composable
private fun Hint(message: String) {
    Text(message, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
}

/** Where gateway voice (ApiServerVoiceUi.kt) puts its controls on the page; [None] for no voice. */
internal interface ApiServerVoiceSlots {
    /** Under a finished reply: Read aloud. */
    @Composable fun replyActions(reply: String) {}

    /** Beside the message field: speak a message. */
    @Composable fun composerAction() {}

    /** On About: whether the server has Hermes's voices. */
    @Composable fun about() {}

    object None : ApiServerVoiceSlots
}
