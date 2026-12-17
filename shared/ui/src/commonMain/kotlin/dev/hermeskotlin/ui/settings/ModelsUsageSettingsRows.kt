package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Zap
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.models.ModelsApi
import dev.hermeskotlin.core.models.ReasoningEffort
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.AssistantModelChoice
import dev.hermeskotlin.core.settings.ReplyLength
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.ModelPickerState
import dev.hermeskotlin.ui.chat.ModelSheet
import dev.hermeskotlin.ui.chat.effortLabel
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Settings › Chat: how long replies should be, and whether a concise directive drops itself for brief models. */
@Composable
internal fun ModelsUsageChatRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val usage = settings.modelsUsage
    val names = mapOf(
        ReplyLength.Default to stringResource(Res.string.models_usage_length_default),
        ReplyLength.Concise to stringResource(Res.string.models_usage_length_concise),
        ReplyLength.Balanced to stringResource(Res.string.models_usage_length_balanced),
        ReplyLength.Detailed to stringResource(Res.string.models_usage_length_detailed),
    )
    Divider()
    Field(stringResource(Res.string.models_usage_length_title), stringResource(Res.string.models_usage_length_detail)) {
        SegmentedControl(
            options = ReplyLength.entries,
            selected = usage.replyLength,
            onSelect = { length -> onUpdate { it.copy(modelsUsage = it.modelsUsage.copy(replyLength = length)) } },
            optionLabel = { names.getValue(it) },
        )
    }
    if (usage.replyLength == ReplyLength.Concise) {
        SwitchRow(
            title = stringResource(Res.string.models_usage_length_auto),
            detail = stringResource(Res.string.models_usage_length_auto_detail),
            checked = usage.replyLengthAutoOff,
            onCheckedChange = { on -> onUpdate { it.copy(modelsUsage = it.modelsUsage.copy(replyLengthAutoOff = on)) } },
        )
    }
}

/**
 * Settings › Voice: the model (and thinking level) the digital assistant's new chats answer with; phone only. Hidden
 * where the app's objects aren't there (previews, tests without Koin).
 */
@Composable
internal fun AssistantModelRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    val models = remember { KoinPlatform.getKoinOrNull()?.getOrNull<ModelsApi>() } ?: return
    var open by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(ModelPickerState()) }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        picker = picker.copy(loading = true, error = null)
        picker = runCatching { models.options() }.fold(
            { ModelPickerState(catalog = it) },
            { ModelPickerState(error = it.message.orEmpty()) },
        )
    }
    val choice = settings.assistantModel
    val effortName = ReasoningEffort.fromWire(choice?.effort)?.let { effortLabel(it) }
    Divider()
    NavRow(
        title = stringResource(Res.string.models_usage_assistant_model),
        detail = choice?.model?.let { listOfNotNull(it, effortName).joinToString(" · ") }
            ?: stringResource(Res.string.models_usage_assistant_model_none),
        icon = Lucide.Zap,
        onClick = { open = true },
    )
    ModelSheet(
        visible = open,
        onDismiss = { open = false },
        state = ChatState(model = choice?.model, provider = choice?.provider, reasoningEffort = choice?.effort),
        picker = picker,
        onRefresh = {},
        onSelectModel = { option ->
            onUpdate { it.copy(assistantModel = (it.assistantModel ?: AssistantModelChoice()).copy(model = option.id, provider = option.provider)) }
        },
        onSelectEffort = { effort -> onUpdate { it.copy(assistantModel = (it.assistantModel ?: AssistantModelChoice()).copy(effort = effort.wire)) } },
        onFast = {},
        note = stringResource(Res.string.models_usage_assistant_model_note),
        onSettings = onUpdate,
    )
}
