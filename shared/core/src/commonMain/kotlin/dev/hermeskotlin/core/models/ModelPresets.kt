package dev.hermeskotlin.core.models

import kotlinx.serialization.Serializable

/**
 * A saved model setup the model sheet offers as one chip: the model of a provider, and optionally the thinking level
 * (`ReasoningEffort.wire`) and fast mode to go with it. Kept on the device in the settings.
 */
@Serializable
data class ModelPreset(
    val provider: String,
    val model: String,
    val effort: String? = null,
    val fast: Boolean? = null,
) {
    /** What makes two presets the same: one chip per model, level and speed. */
    val key: String get() = "$provider/$model/${effort.orEmpty()}/${fast ?: ""}"

    /** The chip's words: the model's name, then its thinking level and Fast when they're set. */
    fun label(effortName: (ReasoningEffort) -> String = { it.label }, fastName: String = "Fast"): String =
        listOfNotNull(
            displayModelName(model),
            ReasoningEffort.fromWire(effort)?.let(effortName),
            fastName.takeIf { fast == true },
        ).joinToString(" · ")

    companion object {
        /** The most presets kept; saving one more drops the oldest. */
        const val MAX = 12
    }
}

/** These presets with [preset] saved last (moved there if it was saved before), keeping the newest [ModelPreset.MAX]. */
fun List<ModelPreset>.withPreset(preset: ModelPreset): List<ModelPreset> =
    (filterNot { it.key == preset.key } + preset).takeLast(ModelPreset.MAX)

/** These presets without [preset]. */
fun List<ModelPreset>.withoutPreset(preset: ModelPreset): List<ModelPreset> = filterNot { it.key == preset.key }

/** The preset for a chat running [option] at [effort], fast or not; null without a model. */
fun presetOf(option: ModelOption?, effort: ReasoningEffort?, fast: Boolean): ModelPreset? = option?.let {
    ModelPreset(
        provider = it.provider,
        model = it.id,
        effort = effort?.wire?.takeIf { _ -> it.reasoning },
        fast = fast.takeIf { _ -> it.fast },
    )
}
