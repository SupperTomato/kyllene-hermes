package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.CalendarDays
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Contact
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.HeartPulse
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.PlugZap
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.access.ConnectorStatus
import dev.hermeskotlin.core.phone.access.PhoneAccessOps
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.core.phone.access.PhoneAgentAccess
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrant
import dev.hermeskotlin.core.phone.access.PhoneApprovalSpan
import dev.hermeskotlin.core.phone.access.PhonePerson
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.background
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.PlatformBackHandler
import dev.hermeskotlin.ui.components.relativeTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.sessions.SubpageHeader
import kotlinx.coroutines.launch
import kotlin.time.Clock
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings → Phone tools, phone access: the official connector (phone tools on a Hermes without herald-push) with what
 * each agent may use, approvals given for a while, the people list and daily Health summaries, the phone-data guard and
 * the activity log. Called from the Phone tools page with one line; the pages open over it.
 */
@Composable
internal fun PhoneAccessSections(
    settings: AppSettings,
    onPhone: Boolean,
    status: ConnectorStatus,
    agents: List<PhoneAgentAccess>,
    approvals: List<PhoneApprovalGrant>,
    people: Int,
    activity: Int,
    onConnector: (Boolean) -> Unit,
    onOpen: (PhoneAccessPage) -> Unit,
    onRevoke: (String) -> Unit,
    onRevokeAll: () -> Unit,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
) {
    if (onPhone && settings.phoneTools) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Section(stringResource(Res.string.p3access_section_connector)) {
                SwitchRow(
                    title = stringResource(Res.string.p3access_connector_title),
                    detail = connectorLine(settings, status),
                    checked = settings.phoneConnector,
                    onCheckedChange = onConnector,
                    icon = Lucide.PlugZap,
                )
                if (settings.phoneConnector) {
                    Divider()
                    val given = agents.count { it.effectiveGrants(settings.enabledPhoneTools()).isNotEmpty() }
                    NavRow(
                        stringResource(Res.string.p3access_agents_title),
                        if (given == 0) stringResource(Res.string.p3access_agents_none) else stringResource(Res.string.p3access_agents_count, given),
                        Lucide.Bot,
                        onClick = { onOpen(PhoneAccessPage.Agents) },
                    )
                }
            }
            if (settings.phoneConnector) {
                val names = grantNames()
                // What the agent will be able to do, said before anything is shared.
                val lines = agents.mapNotNull { agent ->
                    val grants = agent.effectiveGrants(settings.enabledPhoneTools())
                    if (grants.isEmpty()) null else agent.profile to grants
                }
                Text(
                    if (lines.isEmpty()) {
                        stringResource(Res.string.p3access_connector_note)
                    } else {
                        lines.joinToString("\n") { (profile, grants) ->
                            "$profile: " + grants.joinToString(", ") { names[it] ?: it }
                        }
                    },
                    style = Theme[typography][bodySmall],
                    color = Theme[colors][textTertiary],
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
    if (approvals.isNotEmpty()) {
        Section(stringResource(Res.string.p3access_section_approvals)) {
            approvals.forEachIndexed { i, grant ->
                if (i > 0) Divider()
                ApprovalRow(grant, nowMillis, onRevoke = { onRevoke(grant.tool) })
            }
            Divider()
            ActionRow(stringResource(Res.string.p3access_revoke_all), Lucide.Eraser, onRevokeAll)
        }
    }
    if (onPhone) {
        Section(stringResource(Res.string.p3access_section_shared)) {
            NavRow(
                stringResource(Res.string.p3access_people_title),
                if (people == 0) stringResource(Res.string.p3access_people_none) else stringResource(Res.string.p3access_people_count, people),
                Lucide.Contact,
                onClick = { onOpen(PhoneAccessPage.People) },
            )
            Divider()
            NavRow(
                stringResource(Res.string.p3access_health_sync_title),
                stringResource(if (settings.healthDailySync) Res.string.p3access_health_sync_on else Res.string.p3access_health_sync_off),
                Lucide.HeartPulse,
                onClick = { onOpen(PhoneAccessPage.HealthSync) },
            )
        }
    }
    Section(stringResource(Res.string.p3access_section_privacy)) {
        SwitchRow(
            title = stringResource(Res.string.p3access_guard_title),
            detail = stringResource(Res.string.p3access_guard_detail),
            checked = settings.phoneDataGuard,
            onCheckedChange = { on -> onSettings { it.copy(phoneDataGuard = on) } },
            icon = Lucide.ShieldCheck,
        )
        Divider()
        NavRow(
            stringResource(Res.string.p3access_log_title),
            if (activity == 0) stringResource(Res.string.p3access_log_empty) else stringResource(Res.string.p3access_log_count, activity),
            Lucide.History,
            onClick = { onOpen(PhoneAccessPage.Activity) },
        )
    }
}

@Composable
private fun connectorLine(settings: AppSettings, status: ConnectorStatus): String {
    if (!settings.phoneConnector) return stringResource(Res.string.p3access_connector_detail)
    return when (status.state) {
        ConnectorStatus.State.Off, ConnectorStatus.State.Checking -> stringResource(Res.string.p3access_connector_checking)
        ConnectorStatus.State.Offline -> stringResource(Res.string.phone_status_offline)
        ConnectorStatus.State.HeraldPush -> stringResource(Res.string.p3access_connector_herald_push)
        ConnectorStatus.State.NotInstalled -> stringResource(Res.string.p3access_connector_missing)
        ConnectorStatus.State.NoAgents -> stringResource(Res.string.p3access_connector_no_agents)
        ConnectorStatus.State.On -> stringResource(Res.string.p3access_connector_on, status.registered.sorted().joinToString(", "))
        ConnectorStatus.State.Failed -> status.detail ?: stringResource(Res.string.phone_status_refused)
    }
}

@Composable
private fun ApprovalRow(grant: PhoneApprovalGrant, nowMillis: Long, onRevoke: () -> Unit) {
    val tool = PhoneTool.byId(grant.tool)
    val name = tool?.let { stringResource(it.titleRes) } ?: grant.tool
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(tool?.icon ?: Lucide.Clock)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(name, style = Theme[typography][body], color = Theme[colors][text])
            val left = ((grant.untilMillis - nowMillis) / 60_000).coerceAtLeast(1)
            Text(
                when {
                    grant.untilMillis == Long.MAX_VALUE -> stringResource(Res.string.p3access_until_revoked)
                    left >= 60 -> stringResource(Res.string.p3access_hours_left, ((left + 30) / 60).toInt())
                    else -> stringResource(Res.string.p3access_minutes_left, left.toInt())
                },
                style = Theme[typography][bodySmall],
                color = Theme[colors][textTertiary],
            )
        }
        IconButton(Lucide.Trash2, stringResource(Res.string.p3access_revoke, name), onClick = onRevoke, iconSize = 18.dp)
    }
}

/** Allow for a while, under a phone tool's question in Luna: the next changes of that tool run without asking. */
@Composable
internal fun PhoneQuestionTimedAllow(allowFor: (PhoneApprovalSpan) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.p3access_allow_for), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.p3access_span_10_min), onClick = { allowFor(PhoneApprovalSpan.TenMinutes) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.p3access_span_hour), onClick = { allowFor(PhoneApprovalSpan.Hour) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
            Button(stringResource(Res.string.p3access_span_revoked), onClick = { allowFor(PhoneApprovalSpan.UntilRevoked) }, variant = ButtonVariant.Secondary, size = ButtonSize.Small)
        }
    }
}

/** The page [page] opens over Settings → Phone tools. */
@Composable
internal fun PhoneAccessPages(
    page: PhoneAccessPage,
    viewModel: PhoneAccessViewModel,
    toolAccess: PhoneToolAccess,
    onOpen: (PhoneAccessPage) -> Unit,
    onBack: () -> Unit,
) {
    PlatformBackHandler(enabled = true, onBack = onBack)
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val platform = rememberPhoneAccessPlatform { viewModel.addPeople(it) }
    when (page) {
        PhoneAccessPage.Agents -> {
            val profiles by viewModel.profiles.collectAsStateWithLifecycle()
            val names = grantNames()
            LaunchedEffect(Unit) { viewModel.refresh() }
            AccessPage(stringResource(Res.string.p3access_agents_title), onBack) {
                Text(stringResource(Res.string.p3access_agents_intro), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 6.dp))
                Section(stringResource(Res.string.p3access_section_agents)) {
                    profiles.forEachIndexed { i, profile ->
                        if (i > 0) Divider()
                        val agent = agents.firstOrNull { it.profile == profile }
                        val grants = agent?.effectiveGrants(settings.enabledPhoneTools()).orEmpty()
                        NavRow(
                            profile,
                            if (grants.isEmpty()) stringResource(Res.string.p3access_agent_nothing) else grants.joinToString(", ") { names[it] ?: it },
                            Lucide.Bot,
                            onClick = { onOpen(PhoneAccessPage.Agent(profile)) },
                        )
                    }
                }
            }
        }
        is PhoneAccessPage.Agent -> AgentPage(page.profile, viewModel, settings, toolAccess, platform, onBack)
        PhoneAccessPage.People -> PeoplePage(viewModel, platform, onBack)
        PhoneAccessPage.Activity -> ActivityPage(viewModel, onBack)
        PhoneAccessPage.HealthSync -> HealthSyncPage(viewModel, settings, platform, onBack)
    }
}

@Composable
private fun AccessPage(heading: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Theme[colors][background]).halo().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            SubpageHeader(heading, onBack = onBack)
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) { content() }
        }
    }
}

/** What one agent may use: its grants, then the calendars, Health categories and contact details within them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentPage(
    profile: String,
    viewModel: PhoneAccessViewModel,
    settings: AppSettings,
    toolAccess: PhoneToolAccess,
    platform: PhoneAccessPlatform,
    onBack: () -> Unit,
) {
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val agent = agents.firstOrNull { it.profile == profile } ?: PhoneAgentAccess(profile)
    val calendars by viewModel.deviceCalendars.collectAsStateWithLifecycle()
    val calendarNeeds = toolAccess.missing(PhoneTool.Calendar)
    LaunchedEffect(calendarNeeds) { viewModel.loadCalendars() }
    val enabled = settings.enabledPhoneTools()
    fun save(change: (PhoneAgentAccess) -> PhoneAgentAccess) = viewModel.setAgent(change(agent))
    AccessPage(stringResource(Res.string.p3access_agent_title, profile), onBack) {
        Text(stringResource(Res.string.p3access_agent_intro), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 6.dp))
        Section(stringResource(Res.string.p3access_section_grants)) {
            PhoneAccessOps.GRANTS.forEachIndexed { i, grant ->
                if (i > 0) Divider()
                val tool = PhoneAccessOps.toolFor(grant)
                val toolOff = tool != null && tool !in enabled
                SwitchRow(
                    title = stringResource(grantTitle(grant)),
                    detail = if (toolOff && tool != null) stringResource(Res.string.p3access_tool_off, stringResource(tool.titleRes)) else stringResource(grantDetail(grant)),
                    checked = grant in agent.grants,
                    onCheckedChange = { on -> save { it.copy(grants = if (on) it.grants + grant else it.grants - grant) } },
                    icon = tool?.icon,
                )
            }
        }
        // Round 3's tools (PhoneTools3Settings.kt).
        PhoneTools3AgentGrants(agent, enabled) { viewModel.setAgent(it) }
        val calendarGrant = PhoneAccessOps.CALENDAR_READ in agent.grants || PhoneAccessOps.CALENDAR_WRITE in agent.grants
        if (calendarGrant) {
            Section(stringResource(Res.string.p3access_section_calendars)) {
                if (calendarNeeds != null) {
                    ActionRow(stringResource(Res.string.phone_allow), Lucide.ShieldCheck) { toolAccess.request(PhoneTool.Calendar) }
                } else if (calendars.isEmpty()) {
                    Text(stringResource(Res.string.p3access_no_calendars), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(14.dp))
                }
                calendars.forEachIndexed { i, cal ->
                    if (i > 0 || calendarNeeds != null) Divider()
                    val shared = agent.calendars.firstOrNull { it.id == cal.id }
                    SwitchRow(
                        title = cal.title,
                        detail = stringResource(
                            when {
                                shared == null -> Res.string.p3access_calendar_not_shared
                                shared.writable -> Res.string.p3access_calendar_writable
                                else -> Res.string.p3access_calendar_read_only
                            },
                        ),
                        checked = shared != null,
                        onCheckedChange = { on ->
                            save { a ->
                                a.copy(calendars = if (on) (a.calendars + cal.copy(writable = false)).take(PhoneAgentAccess.MAX_CALENDARS) else a.calendars.filter { it.id != cal.id })
                            }
                        },
                        icon = Lucide.CalendarDays,
                    )
                    if (shared != null && cal.writable && PhoneAccessOps.CALENDAR_WRITE in agent.grants) {
                        Divider()
                        SwitchRow(
                            title = stringResource(Res.string.p3access_calendar_add_here),
                            detail = null,
                            checked = shared.writable,
                            onCheckedChange = { on -> save { a -> a.copy(calendars = a.calendars.map { if (it.id == cal.id) it.copy(writable = on) else it }) } },
                        )
                    }
                }
            }
        }
        if (PhoneAccessOps.HEALTH_READ in agent.grants) {
            Section(stringResource(Res.string.p3access_section_health_read)) {
                MetricChips(PhoneAccessOps.HEALTH_READABLE, agent.healthRead) { metric, on ->
                    save { it.copy(healthRead = if (on) it.healthRead + metric else it.healthRead - metric) }
                }
            }
        }
        if (PhoneAccessOps.HEALTH_WRITE in agent.grants) {
            Section(stringResource(Res.string.p3access_section_health_write)) {
                MetricChips(PhoneAccessOps.HEALTH_LOGGABLE, agent.healthWrite) { metric, on ->
                    save { it.copy(healthWrite = if (on) it.healthWrite + metric else it.healthWrite - metric) }
                }
            }
        }
        val healthRead = if (PhoneAccessOps.HEALTH_READ in agent.grants) agent.healthRead else emptySet()
        val healthWrite = if (PhoneAccessOps.HEALTH_WRITE in agent.grants) agent.healthWrite else emptySet()
        if (platform.healthMissing(healthRead, healthWrite)) {
            ActionRow(stringResource(Res.string.p3access_allow_health), Lucide.ShieldCheck) { platform.requestHealth(healthRead, healthWrite) }
        }
        if (PhoneAccessOps.CONTACTS_READ in agent.grants) {
            Section(stringResource(Res.string.p3access_section_contact_fields)) {
                FlowRow(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (field in PhoneAccessOps.CONTACT_FIELDS) {
                        val on = field in agent.contactFields
                        Chip(stringResource(contactFieldLabel(field)), selected = on, onClick = {
                            save { it.copy(contactFields = if (on) it.contactFields - field else it.contactFields + field) }
                        })
                    }
                }
            }
        }
        var removing by remember { mutableStateOf(false) }
        ActionRow(stringResource(Res.string.p3access_agent_remove), Lucide.Trash2) { removing = true }
        Dialog(
            visible = removing,
            onDismissRequest = { removing = false },
            title = stringResource(Res.string.p3access_agent_remove_title, profile),
            message = stringResource(Res.string.p3access_agent_remove_message),
            actions = {
                Button(stringResource(Res.string.common_cancel), onClick = { removing = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
                Button(stringResource(Res.string.common_remove), onClick = {
                    removing = false
                    viewModel.removeAgent(profile)
                    onBack()
                }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetricChips(metrics: List<String>, chosen: Set<String>, onChange: (String, Boolean) -> Unit) {
    FlowRow(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (metric in metrics) {
            val on = metric in chosen
            Chip(stringResource(metricLabel(metric)), selected = on, onClick = { onChange(metric, !on) })
        }
    }
}

/** The people list: who to tell Hermes about, with who they are to the user. */
@Composable
private fun PeoplePage(viewModel: PhoneAccessViewModel, platform: PhoneAccessPlatform, onBack: () -> Unit) {
    val people by viewModel.people.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<PhonePerson?>(null) }
    var clearing by remember { mutableStateOf(false) }
    AccessPage(stringResource(Res.string.p3access_people_title), onBack) {
        Text(stringResource(Res.string.p3access_people_intro), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 6.dp))
        Section(stringResource(Res.string.p3access_section_people)) {
            platform.pickPeople?.let { pick -> ActionRow(stringResource(Res.string.p3access_people_add), Lucide.Plus, pick) }
            people.forEach { person ->
                Divider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { editing = person }.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconTile(Lucide.Contact)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(person.name, style = Theme[typography][body], color = Theme[colors][text])
                        Text(
                            listOfNotNull(person.relation, person.birthday?.let { b -> stringResource(Res.string.p3access_birthday_line, b) })
                                .joinToString(" · ").ifEmpty { stringResource(Res.string.p3access_person_tap) },
                            style = Theme[typography][bodySmall],
                            color = Theme[colors][textTertiary],
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (people.isNotEmpty()) {
                Divider()
                ActionRow(stringResource(Res.string.p3access_people_clear), Lucide.Eraser) { clearing = true }
            }
        }
    }
    PersonDialog(editing, onDismiss = { editing = null }, onSave = { id, relation, birthday ->
        viewModel.setRelation(id, relation)
        viewModel.setBirthday(id, birthday)
        editing = null
    }, onRemove = {
        viewModel.removePerson(it)
        editing = null
    })
    Dialog(
        visible = clearing,
        onDismissRequest = { clearing = false },
        title = stringResource(Res.string.p3access_people_clear_title),
        message = stringResource(Res.string.p3access_people_clear_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { clearing = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.common_remove), onClick = {
                clearing = false
                viewModel.clearPeople()
            }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

@Composable
private fun PersonDialog(person: PhonePerson?, onDismiss: () -> Unit, onSave: (String, String, String?) -> Unit, onRemove: (String) -> Unit) {
    var shown by remember { mutableStateOf(person) }
    if (person != null) shown = person
    val p = shown ?: return
    val relation = remember(p.id) { TextFieldState(p.relation.orEmpty()) }
    val birthday = remember(p.id) { TextFieldState(p.birthday.orEmpty()) }
    Dialog(
        visible = person != null,
        onDismissRequest = onDismiss,
        title = p.name,
        actions = {
            Button(stringResource(Res.string.common_remove), onClick = { onRemove(p.id) }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.p3access_save), onClick = {
                onSave(p.id, relation.text.toString(), birthday.text.toString().trim().ifEmpty { null })
            }, size = ButtonSize.Small)
        },
    ) {
        TextField(relation, label = stringResource(Res.string.p3access_relation_label), placeholder = stringResource(Res.string.p3access_relation_hint))
        TextField(birthday, label = stringResource(Res.string.p3access_birthday_label), placeholder = "1990-04-21")
    }
}

/** Every action and lookup the agent ran on the phone, newest first, to copy out or clear. */
@Composable
private fun ActivityPage(viewModel: PhoneAccessViewModel, onBack: () -> Unit) {
    val entries by viewModel.activity.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }
    val nowMillis = Clock.System.now().toEpochMilliseconds()
    AccessPage(stringResource(Res.string.p3access_log_title), onBack) {
        Text(stringResource(Res.string.p3access_log_intro), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 6.dp))
        PhoneTools4RecordNote()
        if (entries.isNotEmpty()) {
            Section(stringResource(Res.string.p3access_section_log_actions)) {
                ActionRow(stringResource(Res.string.p3access_log_copy), Lucide.Copy) {
                    scope.launch { clipboard.setClipEntry(plainTextClipEntry(viewModel.logCsv())) }
                }
                Divider()
                ActionRow(stringResource(Res.string.p3access_log_clear), Lucide.Eraser) { clearing = true }
            }
        }
        Section(stringResource(Res.string.p3access_section_log)) {
            if (entries.isEmpty()) {
                Text(stringResource(Res.string.p3access_log_empty), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(14.dp))
            }
            entries.take(MAX_SHOWN).forEachIndexed { i, entry ->
                if (i > 0) Divider()
                ActivityRow(entry, nowMillis)
            }
        }
    }
    Dialog(
        visible = clearing,
        onDismissRequest = { clearing = false },
        title = stringResource(Res.string.p3access_log_clear_title),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { clearing = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.p3access_log_clear), onClick = {
                clearing = false
                viewModel.clearLog()
            }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

private const val MAX_SHOWN = 200

@Composable
private fun ActivityRow(entry: PhoneActivity, nowMillis: Long) {
    val tool = PhoneTool.byId(entry.what) ?: PhoneAccessOps.toolForOperation(entry.what)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(tool?.icon ?: Lucide.Link)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                listOfNotNull(tool?.let { stringResource(it.titleRes) }, entry.what.takeIf { PhoneTool.byId(it) == null }).joinToString(" · "),
                style = Theme[typography][body],
                color = Theme[colors][text],
            )
            val age = relativeTime(entry.atMillis / 1000.0, nowMillis).let {
                if (it == "now") stringResource(Res.string.phone_just_now) else stringResource(Res.string.phone_ago, it)
            }
            val outcome = phoneTools4RefusedText(entry) ?: stringResource(
                when (entry.outcome) {
                    PhoneActivity.Outcome.Done -> Res.string.p3access_outcome_done
                    PhoneActivity.Outcome.Refused -> Res.string.p3access_outcome_refused
                    PhoneActivity.Outcome.Failed -> Res.string.p3access_outcome_failed
                },
            )
            Text(
                listOfNotNull(age, entry.profile, outcome, entry.reason).joinToString(" · "),
                style = Theme[typography][bodySmall],
                color = if (entry.outcome == PhoneActivity.Outcome.Done) Theme[colors][textTertiary] else Theme[colors][danger],
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            PhoneTools4AskedLine(entry)
        }
    }
}

/** Daily Health summaries: the switch, the categories, Sync now and Delete all sent. */
@Composable
private fun HealthSyncPage(viewModel: PhoneAccessViewModel, settings: AppSettings, platform: PhoneAccessPlatform, onBack: () -> Unit) {
    val status by viewModel.healthStatus.collectAsStateWithLifecycle()
    val sending by viewModel.sending.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }
    AccessPage(stringResource(Res.string.p3access_health_sync_title), onBack) {
        Text(stringResource(Res.string.p3access_health_sync_intro), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], modifier = Modifier.padding(horizontal = 6.dp))
        Section(stringResource(Res.string.p3access_health_sync_title)) {
            SwitchRow(
                title = stringResource(Res.string.p3access_health_sync_switch),
                detail = when {
                    status.error != null -> status.error
                    status.lastDay != null -> stringResource(Res.string.p3access_health_sync_last, status.lastDay.orEmpty())
                    else -> stringResource(Res.string.p3access_health_sync_detail)
                },
                checked = settings.healthDailySync,
                onCheckedChange = { on -> viewModel.update { it.copy(healthDailySync = on) } },
                icon = Lucide.HeartPulse,
            )
            if (settings.healthDailySync) {
                Divider()
                MetricChips(listOf("steps", "active_energy", "walking_running_distance", "exercise_minutes", "sleep", "workouts",
                    "heart_rate", "resting_heart_rate", "weight", "water"), settings.healthDailyMetrics.toSet()) { metric, on ->
                    viewModel.update { s -> s.copy(healthDailyMetrics = if (on) (s.healthDailyMetrics + metric).distinct() else s.healthDailyMetrics - metric) }
                }
                if (platform.healthMissing(settings.healthDailyMetrics.toSet(), emptySet())) {
                    Divider()
                    ActionRow(stringResource(Res.string.p3access_allow_health), Lucide.ShieldCheck) { platform.requestHealth(settings.healthDailyMetrics.toSet(), emptySet()) }
                }
                Divider()
                ActionRow(stringResource(if (sending) Res.string.p3access_health_sync_working else Res.string.p3access_health_sync_now), Lucide.RefreshCw) {
                    if (!sending) viewModel.syncHealthNow()
                }
            }
            Divider()
            ActionRow(stringResource(Res.string.p3access_health_delete), Lucide.Trash2) { deleting = true }
        }
    }
    Dialog(
        visible = deleting,
        onDismissRequest = { deleting = false },
        title = stringResource(Res.string.p3access_health_delete_title),
        message = stringResource(Res.string.p3access_health_delete_message),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { deleting = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(stringResource(Res.string.common_remove), onClick = {
                deleting = false
                viewModel.deleteHealthSent()
            }, variant = ButtonVariant.Danger, size = ButtonSize.Small)
        },
    )
}

private fun grantTitle(grant: String): StringResource = when (grant) {
    PhoneAccessOps.CALENDAR_READ -> Res.string.p3access_grant_calendar_read
    PhoneAccessOps.CALENDAR_WRITE -> Res.string.p3access_grant_calendar_write
    PhoneAccessOps.CONTACTS_READ -> Res.string.p3access_grant_contacts
    PhoneAccessOps.LOCATION_READ -> Res.string.p3access_grant_location
    PhoneAccessOps.HEALTH_READ -> Res.string.p3access_grant_health_read
    PhoneAccessOps.HEALTH_WRITE -> Res.string.p3access_grant_health_write
    else -> Res.string.p3access_grant_alarms
}

private fun grantDetail(grant: String): StringResource = when (grant) {
    PhoneAccessOps.CALENDAR_READ -> Res.string.p3access_grant_calendar_read_detail
    PhoneAccessOps.CALENDAR_WRITE -> Res.string.p3access_grant_calendar_write_detail
    PhoneAccessOps.CONTACTS_READ -> Res.string.p3access_grant_contacts_detail
    PhoneAccessOps.LOCATION_READ -> Res.string.p3access_grant_location_detail
    PhoneAccessOps.HEALTH_READ -> Res.string.p3access_grant_health_read_detail
    PhoneAccessOps.HEALTH_WRITE -> Res.string.p3access_grant_health_write_detail
    else -> Res.string.p3access_grant_alarms_detail
}

/** Every grant's short name, read where a composable can. */
@Composable
private fun grantNames(): Map<String, String> = PhoneAccessOps.GRANTS.associateWith { stringResource(grantTitle(it)) }

private fun contactFieldLabel(field: String): StringResource = when (field) {
    "phone" -> Res.string.p3access_field_phone
    "email" -> Res.string.p3access_field_email
    "birthday" -> Res.string.p3access_field_birthday
    else -> Res.string.p3access_field_address
}

/** A Health category's name in the app's language. */
internal fun metricLabel(metric: String): StringResource = when (metric) {
    "steps" -> Res.string.p3access_m_steps
    "walking_running_distance" -> Res.string.p3access_m_distance
    "flights_climbed" -> Res.string.p3access_m_floors
    "active_energy" -> Res.string.p3access_m_active_energy
    "resting_energy" -> Res.string.p3access_m_resting_energy
    "exercise_minutes" -> Res.string.p3access_m_exercise
    "heart_rate" -> Res.string.p3access_m_heart_rate
    "resting_heart_rate" -> Res.string.p3access_m_resting_heart_rate
    "heart_rate_variability" -> Res.string.p3access_m_hrv
    "vo2_max" -> Res.string.p3access_m_vo2_max
    "respiratory_rate" -> Res.string.p3access_m_respiratory_rate
    "blood_oxygen" -> Res.string.p3access_m_blood_oxygen
    "blood_pressure" -> Res.string.p3access_m_blood_pressure
    "blood_glucose" -> Res.string.p3access_m_blood_glucose
    "lean_body_mass" -> Res.string.p3access_m_lean_mass
    "height" -> Res.string.p3access_m_height
    "weight" -> Res.string.p3access_m_weight
    "body_fat" -> Res.string.p3access_m_body_fat
    "sleep" -> Res.string.p3access_m_sleep
    "workouts" -> Res.string.p3access_m_workouts
    "water" -> Res.string.p3access_m_water
    "dietary_energy" -> Res.string.p3access_m_calories
    "protein" -> Res.string.p3access_m_protein
    "carbohydrates" -> Res.string.p3access_m_carbs
    "fat" -> Res.string.p3access_m_fat
    "sugar" -> Res.string.p3access_m_sugar
    "fiber" -> Res.string.p3access_m_fiber
    "sodium" -> Res.string.p3access_m_sodium
    "caffeine" -> Res.string.p3access_m_caffeine
    else -> Res.string.p3access_m_other
}

/** [PhoneAccessSections] fed from [viewModel]: the one line the Phone tools page calls. */
@Composable
internal fun PhoneAccessSectionsFor(viewModel: PhoneAccessViewModel, onOpen: (PhoneAccessPage) -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val agents by viewModel.agents.collectAsStateWithLifecycle()
    val approvals by viewModel.approvals.collectAsStateWithLifecycle()
    val people by viewModel.people.collectAsStateWithLifecycle()
    val activity by viewModel.activity.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }
    PhoneAccessSections(
        settings = settings,
        onPhone = viewModel.onPhone,
        status = status,
        agents = agents,
        approvals = approvals,
        people = people.size,
        activity = activity.size,
        onConnector = viewModel::setConnector,
        onOpen = onOpen,
        onRevoke = viewModel::revoke,
        onRevokeAll = viewModel::revokeAll,
        onSettings = viewModel::update,
    )
}
