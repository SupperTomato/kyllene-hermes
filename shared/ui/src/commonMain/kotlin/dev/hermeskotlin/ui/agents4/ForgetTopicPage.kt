package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.SquareCheck
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.agents4.ForgetTopic
import dev.hermeskotlin.core.agents4.ForgetTopicBot
import dev.hermeskotlin.core.agents4.ForgetTopicReport
import dev.hermeskotlin.core.agents4.ForgetTopicResult
import dev.hermeskotlin.core.agents4.RememberedEntry
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.AdminHint
import dev.hermeskotlin.ui.admin.AdminScaffold
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** "Forget a topic" on a profile's Memory page (admin/MemoryPage.kt): opens the page over the app. */
@Composable
internal fun ForgetTopicEntry(gateway: GatewayUrl, profile: String?) {
    Section(stringResource(Res.string.ag4_forget_section)) {
        ActionRow(stringResource(Res.string.ag4_forget_title), Lucide.Eraser) { Agents4Pages.open(Agents4Page.ForgetTopic(gateway, profile)) }
    }
}

/** Where a search stands, and what came back. */
internal data class ForgetTopicUi(
    val searching: Boolean = false,
    val result: ForgetTopicResult? = null,
    val picked: Set<String> = emptySet(),
    val forgetting: Boolean = false,
    val report: ForgetTopicReport? = null,
    val error: String? = null,
) {
    /** The ticked entries, in the list's order. */
    val pickedEntries: List<RememberedEntry> get() = result?.matches.orEmpty().filter { it.key in picked }
}

/** An entry's key in the picked set: one bot's memory id (ids repeat across bots). */
internal val RememberedEntry.key: String get() = "${profile.orEmpty()}|$id"

/**
 * Search everything the bots remember about one topic, tick what to forget, and remove exactly those entries. Nothing
 * goes before the question that lists every ticked entry by bot and text, and its own Forget button.
 */
@Composable
internal fun ForgetTopicPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit) {
    val koin = remember { runCatching { KoinPlatform.getKoinOrNull() }.getOrNull() }
    val forget = remember(koin) { koin?.getOrNull<ForgetTopic>() }
    val bots = remember(koin) { koin?.getOrNull<BotsApi>() }
    val query = rememberTextFieldState()
    var everyBot by remember { mutableStateOf(true) }
    var ui by remember { mutableStateOf(ForgetTopicUi()) }
    var asking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hermes = stringResource(Res.string.ag4_forget_hermes)
    fun search() {
        val topic = query.text.toString()
        if (forget == null || topic.isBlank()) return
        ui = ForgetTopicUi(searching = true)
        scope.launch {
            ui = try {
                val targets = forgetTopicTargets(bots, profile, everyBot, hermes)
                ForgetTopicUi(result = forget.search(gateway, targets, topic))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ForgetTopicUi(error = e.message ?: "")
            }
        }
    }
    ForgetTopicView(
        query = query,
        everyBot = everyBot,
        onEveryBot = { everyBot = it },
        ui = ui,
        onSearch = ::search,
        onToggle = { entry -> ui = ui.copy(picked = if (entry.key in ui.picked) ui.picked - entry.key else ui.picked + entry.key) },
        onAll = { all -> ui = ui.copy(picked = if (all) ui.result?.matches.orEmpty().mapTo(HashSet()) { it.key } else emptySet()) },
        onForget = { asking = true },
        onBack = onBack,
    )
    ForgetTopicConfirm(
        entries = if (asking) ui.pickedEntries else emptyList(),
        onDismiss = { asking = false },
        onConfirm = {
            asking = false
            val going = ui.pickedEntries
            val f = forget ?: return@ForgetTopicConfirm
            ui = ui.copy(forgetting = true)
            scope.launch {
                val report = f.forget(gateway, going)
                // Memory ids are positions plus text: read again, so what's left is listed as it is now.
                val again = runCatching { f.search(gateway, forgetTopicTargets(bots, profile, everyBot, hermes), query.text.toString()) }.getOrNull()
                ui = ForgetTopicUi(result = again ?: ui.result, report = report)
            }
        },
    )
}

/** The bots to search: every bot on the gateway, or only [profile]'s. The launch profile is null. */
internal suspend fun forgetTopicTargets(bots: BotsApi?, profile: String?, everyBot: Boolean, hermesLabel: String): List<ForgetTopicBot> {
    val own = ForgetTopicBot(profile, profile ?: hermesLabel)
    if (!everyBot || bots == null) return listOf(own)
    val roster = runCatching { bots.roster().bots }.getOrNull() ?: return listOf(own)
    return roster.map { bot -> ForgetTopicBot(if (bot.isDefault) null else bot.name, bot.label) }.ifEmpty { listOf(own) }
}

/** The page as drawn, apart from its reads, so snapshots can draw it from sample data. */
@Composable
internal fun ForgetTopicView(
    query: TextFieldState,
    everyBot: Boolean,
    onEveryBot: (Boolean) -> Unit,
    ui: ForgetTopicUi,
    onSearch: () -> Unit,
    onToggle: (RememberedEntry) -> Unit,
    onAll: (Boolean) -> Unit,
    onForget: () -> Unit,
    onBack: () -> Unit,
) {
    AdminScaffold(stringResource(Res.string.ag4_forget_title), onBack, loading = ui.searching || ui.forgetting) {
        AdminHint(stringResource(Res.string.ag4_forget_hint))
        Section(stringResource(Res.string.ag4_forget_topic)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    query,
                    placeholder = stringResource(Res.string.ag4_forget_placeholder),
                    leadingIcon = Lucide.Search,
                    clearable = true,
                    onKeyboardAction = { onSearch() },
                )
                Button(
                    stringResource(Res.string.ag4_forget_search),
                    onClick = onSearch,
                    variant = ButtonVariant.Secondary,
                    size = ButtonSize.Small,
                    leadingIcon = Lucide.Search,
                    enabled = !ui.searching && !ui.forgetting,
                )
            }
            Divider()
            SwitchRow(
                stringResource(Res.string.ag4_forget_every_bot),
                stringResource(Res.string.ag4_forget_every_bot_detail),
                checked = everyBot,
                onCheckedChange = onEveryBot,
            )
        }
        ui.report?.let { report ->
            Text(
                if (report.refused.isEmpty()) stringResource(Res.string.ag4_forget_done, report.removed)
                else stringResource(Res.string.ag4_forget_done_some, report.removed, report.refused.joinToString("; ") { (e, why) -> "${e.botLabel}: ${e.title}" + if (why.isNotBlank()) " ($why)" else "" }),
                style = Theme[typography][bodySmall],
                color = if (report.refused.isEmpty()) Theme[colors][success] else Theme[colors][danger],
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }
        ui.error?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(horizontal = 14.dp)) }
        val result = ui.result ?: return@AdminScaffold
        if (result.unreadable.isNotEmpty()) AdminHint(stringResource(Res.string.ag4_forget_unreadable, result.unreadable.joinToString(", ")))
        if (result.matches.isEmpty()) {
            AdminHint(stringResource(Res.string.ag4_forget_none))
            return@AdminScaffold
        }
        Section(stringResource(Res.string.ag4_forget_found, result.matches.size)) {
            result.matches.forEachIndexed { i, entry ->
                if (i > 0) Divider()
                EntryRow(entry, picked = entry.key in ui.picked, onToggle = { onToggle(entry) })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            val all = ui.picked.size == result.matches.size
            Button(
                stringResource(if (all) Res.string.ag4_forget_none_picked else Res.string.ag4_forget_all),
                onClick = { onAll(!all) },
                variant = ButtonVariant.Ghost,
                size = ButtonSize.Small,
            )
            Button(
                stringResource(Res.string.ag4_forget_button, ui.picked.size),
                onClick = onForget,
                variant = ButtonVariant.Danger,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Eraser,
                enabled = ui.picked.isNotEmpty() && !ui.forgetting,
                loading = ui.forgetting,
            )
        }
    }
}

@Composable
private fun EntryRow(entry: RememberedEntry, picked: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (picked) Res.string.ag4_forget_ticked else Res.string.ag4_forget_unticked)
    Row(
        Modifier
            .fillMaxWidth()
            .handCursor()
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        UnstyledIcon(
            if (picked) Lucide.SquareCheck else Lucide.Square,
            contentDescription = null,
            tint = Theme[colors][if (picked) danger else textTertiary],
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(if (entry.source == "profile") Res.string.ag4_forget_from_user else Res.string.ag4_forget_from_memory, entry.botLabel),
                style = Theme[typography][caption],
                color = Theme[colors][textTertiary],
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(entry.body.trim(), style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The question before anything goes: every ticked entry, by bot and its first words, and Forget. */
@Composable
internal fun ForgetTopicConfirm(entries: List<RememberedEntry>, onDismiss: () -> Unit, onConfirm: () -> Unit, inPlace: Boolean = false) {
    var shown by remember { mutableStateOf(entries) }
    if (entries.isNotEmpty()) shown = entries
    if (shown.isEmpty()) return
    val title = stringResource(Res.string.ag4_forget_confirm_title, shown.size)
    val message = stringResource(Res.string.ag4_forget_confirm_detail)
    val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        Button(stringResource(Res.string.ag4_forget_confirm), onClick = onConfirm, variant = ButtonVariant.Danger, size = ButtonSize.Small)
    }
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(entry.botLabel, style = Theme[typography][caption], color = Theme[colors][textTertiary])
                    Text(entry.body.trim(), style = Theme[typography][bodySmall], color = Theme[colors][text], maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    if (inPlace) DialogCard(title, message, actions = actions, content = content)
    else Dialog(visible = entries.isNotEmpty(), onDismissRequest = onDismiss, title = title, message = message, actions = actions, content = content)
}
