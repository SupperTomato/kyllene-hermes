package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.hermeskotlin.core.chat.ChatState
import dev.hermeskotlin.core.models.ModelOption
import dev.hermeskotlin.core.models.ModelPreset
import dev.hermeskotlin.core.models.ReasoningEffort
import dev.hermeskotlin.core.models.presetOf
import dev.hermeskotlin.core.models.withPreset
import dev.hermeskotlin.core.models.withoutPreset
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.components.Chip
import dev.hermeskotlin.ui.resources.Res
import dev.hermeskotlin.ui.resources.port_preset_fast
import dev.hermeskotlin.ui.resources.port_preset_remove
import dev.hermeskotlin.ui.resources.port_preset_save
import dev.hermeskotlin.ui.LocalAppSettings
import org.jetbrains.compose.resources.stringResource

/**
 * Saved model setups as one-tap chips, and a chip that saves the chat's current one. A tap switches the model, then
 * (once the chat runs it) the thinking level and fast mode the preset holds; a long press removes it.
 */
@Composable
internal fun ModelPresetChips(
    state: ChatState,
    picker: ModelPickerState,
    selection: ModelSelection,
    onSelectModel: (ModelOption) -> Unit,
    onSelectEffort: (ReasoningEffort) -> Unit,
    onFast: (Boolean) -> Unit,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val presets = LocalAppSettings.current.modelPresets
    val option = selection.option
    val effort = state.effort(option)
    val fast = state.fastShown(option)
    val current = remember(option, effort, fast) { presetOf(option, effort, fast) }
    // The preset being applied: its level and speed wait for the switch to its model, which they'd be lost in.
    var applying by remember { mutableStateOf<Pair<ModelOption, ModelPreset>?>(null) }
    LaunchedEffect(selection, applying) {
        val (model, preset) = applying ?: return@LaunchedEffect
        if (!selection.isCurrent(model)) return@LaunchedEffect
        presetFollowUps(preset, model, effort, fast).let { (newEffort, newFast) ->
            newEffort?.let(onSelectEffort)
            newFast?.let(onFast)
        }
        applying = null
    }
    if (presets.isEmpty() && current == null) return
    val effortNames = ReasoningEffort.entries.associateWith { effortLabel(it) }
    val fastName = stringResource(Res.string.port_preset_fast)
    val saveLabel = stringResource(Res.string.port_preset_save)
    val removeLabel = stringResource(Res.string.port_preset_remove)
    val haptics = LocalHapticFeedback.current
    Column(modifier) {
        LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = LunaSheetCardEdge),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(presets, key = { it.key }) { preset ->
                Chip(
                    preset.label({ effortNames.getValue(it) }, fastName),
                    selected = preset.key == current?.key,
                    onClick = {
                        val model = picker.catalog?.find(preset.provider, preset.model)
                            ?: ModelOption(preset.model, preset.provider, reasoning = preset.effort != null, fast = preset.fast != null)
                        applying = model to preset
                        if (!selection.isCurrent(model)) onSelectModel(model)
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSettings { it.copy(modelPresets = it.modelPresets.withoutPreset(preset)) }
                    },
                    onLongClickLabel = removeLabel,
                )
            }
            if (current != null && presets.none { it.key == current.key }) {
                item(key = "save") {
                    Chip("+ $saveLabel", selected = false, onClick = {
                        onSettings { it.copy(modelPresets = it.modelPresets.withPreset(current)) }
                    })
                }
            }
        }
    }
}

/**
 * What applying [preset] still has to set once the chat runs [model]: the thinking level and fast mode it holds, each
 * only when the model takes it and the chat isn't already there; null for nothing to change.
 */
internal fun presetFollowUps(
    preset: ModelPreset,
    model: ModelOption,
    effort: ReasoningEffort?,
    fast: Boolean,
): Pair<ReasoningEffort?, Boolean?> {
    val wantedEffort = ReasoningEffort.fromWire(preset.effort)?.takeIf { it in ReasoningEffort.choicesFor(model) && it != effort }
    val wantedFast = preset.fast?.takeIf { model.fast && it != fast }
    return wantedEffort to wantedFast
}
