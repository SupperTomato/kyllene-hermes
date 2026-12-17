package dev.hermeskotlin.ui.memorybots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.Circle
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.admin.MemoryStatus
import dev.hermeskotlin.core.config.ConfigApi
import dev.hermeskotlin.core.config.configPatch
import dev.hermeskotlin.core.config.with
import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.memorybots.ChatReviews
import dev.hermeskotlin.core.memorybots.LearningSetting
import dev.hermeskotlin.core.memorybots.MemoryFile
import dev.hermeskotlin.core.memorybots.MemoryFill
import dev.hermeskotlin.core.memorybots.PendingWritesApi
import dev.hermeskotlin.core.memorybots.memoryProviderOf
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.NavRow
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

data class MemoryLearningState(
    /** The profile's config values, for the limits and the switches; null until read. */
    val config: JsonObject? = null,
    /** Staged writes waiting, both queues; null when it couldn't be told. */
    val waiting: Int? = null,
    val saving: Set<String> = emptySet(),
    val loadError: AdminNotice? = null,
)

/**
 * The Memory page's learning half, after cedricziel/hermes-app's memory overview and settings: how full each memory
 * file is, the switches that decide what the agent learns, and how many writes wait for the user.
 */
class MemoryLearningViewModel(private val config: ConfigApi, private val pending: PendingWritesApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(MemoryLearningState())
    val state: StateFlow<MemoryLearningState> = _state.asStateFlow()

    override fun reset() {
        _state.value = MemoryLearningState()
    }

    override fun refresh() {
        load({ url, p -> config.values(url, p) }, onError = { e -> _state.update { it.copy(loadError = e) } }) { values ->
            _state.update { it.copy(config = values, loadError = null) }
        }
        val p = profile
        viewModelScope.launch {
            val count = pendingWritesCount(pending, p)
            if (profile == p) _state.update { it.copy(waiting = count) }
        }
    }

    fun set(setting: LearningSetting, on: Boolean) = write(setting.key, setting.valueFor(on))

    fun setReviews(turns: Int) = write(ChatReviews.KEY, JsonPrimitive(turns))

    /** Shows the change at once and saves it as a patch of one key; a refusal says why and reads the values again. */
    private fun write(key: String, value: JsonElement) {
        val url = gateway ?: return
        val p = profile
        _state.update { it.copy(config = (it.config ?: JsonObject(emptyMap())).with(key, value), saving = it.saving + key) }
        viewModelScope.launch {
            val result = config.save(url, p, configPatch(key, value))
            if (gateway != url || profile != p) return@launch
            _state.update { it.copy(saving = it.saving - key) }
            if (result !is ApiResult.Success) {
                failure(result)?.let(::notify)
                (config.values(url, p) as? ApiResult.Success)?.let { fresh -> _state.update { it.copy(config = fresh.value) } }
            }
        }
    }
}

/**
 * What the Memory page shows of the built-in memory: the waiting-for-you row, a fill gauge per file, the learning
 * switches, and a reset that asks which file and can't be set off by one tap. [onReset] erases `user`, `memory` or
 * `all` (MemoryViewModel.eraseBuiltin, `POST /api/memory/reset`).
 */
@Composable
internal fun MemoryBotsMemorySections(
    gateway: GatewayUrl,
    profile: String?,
    status: MemoryStatus,
    resetting: Boolean,
    onReset: (String) -> Unit,
    onOpenWaiting: () -> Unit,
    model: MemoryLearningViewModel = koinViewModel(),
) {
    LaunchedEffect(gateway, profile) { model.bind(gateway, profile) }
    // The sizes change after a reset or an approval: read the rest again with them.
    var seenSizes by remember { mutableStateOf<Map<String, Long>?>(null) }
    LaunchedEffect(status.builtinFiles) {
        if (seenSizes != null && seenSizes != status.builtinFiles) model.refresh()
        seenSizes = status.builtinFiles
    }
    val state by model.state.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    var resetOpen by remember { mutableStateOf(false) }
    val fills = remember(status.builtinFiles, state.config) { MemoryFill.of(status.builtinFiles, state.config) }

    Section(stringResource(Res.string.mbots_waiting_section)) {
        val waiting = state.waiting
        NavRow(
            when {
                waiting == null -> stringResource(Res.string.mbots_waiting_unknown)
                waiting == 0 -> stringResource(Res.string.mbots_waiting_none)
                else -> stringResource(Res.string.mbots_waiting_count, waiting)
            },
            stringResource(Res.string.mbots_waiting_detail),
            Lucide.Inbox,
            onClick = onOpenWaiting,
        )
    }
    Section(stringResource(Res.string.mbots_fill_section)) {
        fills.forEachIndexed { i, fill ->
            if (i > 0) Divider()
            FillRow(fill)
        }
    }
    AdminNoticeLine(notice)
    Section(stringResource(Res.string.mbots_learning_section)) {
        val values = state.config
        if (values == null) {
            state.loadError?.let { AdminHint(noticeText(it)) } ?: AdminLoading()
            return@Section
        }
        LearningSetting.entries.forEachIndexed { i, setting ->
            if (i > 0) Divider()
            val (head, detail) = learningWords(setting)
            SwitchRow(head, detail, setting.isOn(values), onCheckedChange = { model.set(setting, it) }, enabled = setting.key !in state.saving)
        }
        Divider()
        ReviewsRow(ChatReviews.of(values), enabled = ChatReviews.KEY !in state.saving, onPick = model::setReviews)
        Divider()
        AdminValueRow(
            stringResource(Res.string.mbots_provider),
            memoryProviderOf(values).ifBlank { status.active }.ifBlank { stringResource(Res.string.mbots_provider_builtin) },
        )
    }
    Section(stringResource(Res.string.mbots_reset_section)) {
        AdminHint(stringResource(Res.string.mbots_reset_hint))
        AdminButtons {
            Button(
                stringResource(Res.string.mbots_reset_button),
                onClick = { resetOpen = true },
                size = ButtonSize.Small,
                variant = ButtonVariant.Danger,
                leadingIcon = Lucide.Eraser,
                loading = resetting,
                enabled = !resetting,
            )
        }
    }
    ScopedResetDialog(resetOpen, profile, status, onDismiss = { resetOpen = false }) { target ->
        resetOpen = false
        onReset(target)
    }
}

@Composable
private fun learningWords(setting: LearningSetting): Pair<String, String> = when (setting) {
    LearningSetting.Remember -> stringResource(Res.string.mbots_learn_remember) to stringResource(Res.string.mbots_learn_remember_detail)
    LearningSetting.AboutYou -> stringResource(Res.string.mbots_learn_about_you) to stringResource(Res.string.mbots_learn_about_you_detail)
    LearningSetting.AskMemory -> stringResource(Res.string.mbots_learn_ask_memory) to stringResource(Res.string.mbots_learn_ask_memory_detail)
    LearningSetting.AskSkills -> stringResource(Res.string.mbots_learn_ask_skills) to stringResource(Res.string.mbots_learn_ask_skills_detail)
    LearningSetting.InChatUpdates -> stringResource(Res.string.mbots_learn_in_chat) to stringResource(Res.string.mbots_learn_in_chat_detail)
}

@Composable
private fun fileName(file: MemoryFile): String = stringResource(if (file == MemoryFile.User) Res.string.mbots_file_user else Res.string.mbots_file_notes)

@Composable
private fun FillRow(fill: MemoryFill) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(fileName(fill.file), style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
            Text("${fill.percent}%", style = Theme[typography][label], color = Theme[colors][if (fill.nearlyFull) warning else textSecondary])
        }
        val tint = Theme[colors][if (fill.full) danger else if (fill.nearlyFull) warning else accent]
        Box(Modifier.fillMaxWidth().height(6.dp).background(Theme[colors][well], RoundedCornerShape(3.dp))) {
            Box(Modifier.fillMaxWidth(fill.fraction).fillMaxHeight().background(tint, RoundedCornerShape(3.dp)))
        }
        Text(
            stringResource(Res.string.mbots_fill_detail, fill.file.fileName, fill.used.toInt(), fill.limit, fill.left.toInt()),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
        if (fill.nearlyFull) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                UnstyledIcon(Lucide.TriangleAlert, contentDescription = null, tint = Theme[colors][warning], modifier = Modifier.size(14.dp))
                Text(stringResource(if (fill.full) Res.string.mbots_fill_full else Res.string.mbots_fill_nearly), style = Theme[typography][caption], color = Theme[colors][warning])
            }
        }
    }
}

@Composable
private fun ReviewsRow(turns: Int, enabled: Boolean, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.mbots_learn_reviews), style = Theme[typography][body], color = Theme[colors][text])
        Text(stringResource(Res.string.mbots_learn_reviews_detail), style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        val off = stringResource(Res.string.mbots_learn_reviews_off)
        val every = ChatReviews.CHOICES.associateWith { n -> if (n == 0) off else stringResource(Res.string.mbots_learn_reviews_every, n) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (n in (ChatReviews.CHOICES + turns).distinct().sorted()) {
                Chip(every[n] ?: stringResource(Res.string.mbots_learn_reviews_every, n), selected = n == turns, onClick = { if (enabled && n != turns) onPick(n) })
            }
        }
    }
}

/**
 * Which memory to erase, what that deletes (with its size now), and a tick to say it's understood: Delete stays off
 * until then, so one stray tap can't wipe the agent's memory.
 */
@Composable
internal fun ScopedResetDialog(visible: Boolean, profile: String?, status: MemoryStatus, onDismiss: () -> Unit, onReset: (String) -> Unit) {
    var target by remember(visible) { mutableStateOf("memory") }
    var understood by remember(visible) { mutableStateOf(false) }
    val sizes = status.builtinFiles
    val chosen = when (target) {
        "user" -> listOf(MemoryFile.User)
        "memory" -> listOf(MemoryFile.Notes)
        else -> MemoryFile.entries
    }
    val bytes = chosen.sumOf { sizes[it.statusKey] ?: 0L }
    val files = chosen.joinToString(", ") { it.fileName }
    val reset = stringResource(Res.string.mbots_reset_confirm)
    Dialog(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.mbots_reset_title),
        message = stringResource(Res.string.mbots_reset_detail, files, bytesText(bytes), profile ?: stringResource(Res.string.mbots_default_profile)),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = onDismiss, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
            Button(reset, onClick = { onReset(target) }, variant = ButtonVariant.Danger, size = ButtonSize.Small, enabled = understood && bytes > 0)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((value, words) in listOf(
                "user" to stringResource(Res.string.mbots_file_user),
                "memory" to stringResource(Res.string.mbots_file_notes),
                "all" to stringResource(Res.string.mbots_reset_both),
            )) {
                val size = when (value) {
                    "user" -> sizes[MemoryFile.User.statusKey] ?: 0L
                    "memory" -> sizes[MemoryFile.Notes.statusKey] ?: 0L
                    else -> sizes.values.sum()
                }
                Row(
                    Modifier.fillMaxWidth().selectable(selected = target == value, role = Role.RadioButton, onClick = { target = value }).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UnstyledIcon(if (target == value) Lucide.CircleCheck else Lucide.Circle, contentDescription = null, tint = Theme[colors][if (target == value) accent else textTertiary], modifier = Modifier.size(18.dp))
                    Text(words, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
                    Text(bytesText(size), style = Theme[typography][caption], color = Theme[colors][textTertiary])
                }
            }
            Row(
                Modifier.fillMaxWidth().toggleable(understood, role = Role.Checkbox, onValueChange = { understood = it }).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Switch(understood)
                Text(stringResource(Res.string.mbots_reset_understood), style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.weight(1f))
            }
        }
    }
}
