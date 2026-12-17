package dev.hermeskotlin.ui.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import dev.hermeskotlin.core.admin.ModelCapability
import dev.hermeskotlin.core.admin.ModelCapabilityOverride
import dev.hermeskotlin.core.admin.ModelsAdminApi
import dev.hermeskotlin.core.admin.MoaConfig
import dev.hermeskotlin.core.admin.MoaPreset
import dev.hermeskotlin.core.admin.MoaSlot
import dev.hermeskotlin.core.admin.modelOverrides
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import dev.hermeskotlin.ui.settings.SwitchRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The Providers page's model sections: the mixture-of-agents presets (`/api/model/moa`) and what each model is
 * declared to handle (`model_overrides`: pictures, tools, reasoning). Hidden where the app's objects aren't there.
 */
@Composable
internal fun ModelsAdminSections(gateway: GatewayUrl, profile: String?, defaultProvider: String, defaultModel: String) {
    val api = remember { KoinPlatform.getKoinOrNull()?.getOrNull<ModelsAdminApi>() } ?: return
    val scope = rememberCoroutineScope()
    val forms = rememberAdminForm()
    var moa by remember(gateway, profile) { mutableStateOf<MoaConfig?>(null) }
    var overrides by remember(gateway, profile) { mutableStateOf<List<ModelCapabilityOverride>>(emptyList()) }
    var problem by remember(gateway, profile) { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }
    LaunchedEffect(gateway, profile, revision) {
        (api.moa(gateway, profile) as? ApiResult.Success)?.value?.let { moa = it }
        (api.savedConfig(gateway, profile) as? ApiResult.Success)?.value?.let { overrides = modelOverrides(it) }
    }
    fun saveMoa(next: MoaConfig) = scope.launch {
        val result = api.saveMoa(gateway, profile, next)
        problem = if (result is ApiResult.Success) null else result.errorMessage.orEmpty()
        revision++
    }
    val providerLabel = stringResource(Res.string.models_usage_field_provider)
    val modelLabel = stringResource(Res.string.models_usage_field_model)
    val saveLabel = stringResource(Res.string.models_usage_save)
    fun slotForm(title: String, slot: MoaSlot?, onSave: (MoaSlot) -> Unit) = AdminForm(
        title, null,
        listOf(AdminField("provider", providerLabel, initial = slot?.provider.orEmpty()), AdminField("model", modelLabel, initial = slot?.model.orEmpty())),
        saveLabel,
    ) { onSave(MoaSlot(it["provider"].orEmpty().trim(), it["model"].orEmpty().trim(), slot?.enabled ?: true)) }

    moa?.let { config ->
        Section(stringResource(Res.string.models_usage_moa)) {
            AdminHint(stringResource(Res.string.models_usage_moa_intro))
            problem?.let { AdminHint(it) }
            val referenceTitle = stringResource(Res.string.models_usage_moa_reference)
            val aggregatorTitle = stringResource(Res.string.models_usage_moa_aggregator)
            val addTitle = stringResource(Res.string.models_usage_moa_add)
            for (preset in config.presets) {
                Divider()
                SwitchRow(
                    title = preset.name + if (preset.name == config.defaultPreset) " · " + stringResource(Res.string.models_usage_moa_default) else "",
                    detail = null,
                    checked = preset.enabled,
                    onCheckedChange = { on -> saveMoa(config.with(preset.copy(enabled = on))) },
                )
                preset.references.forEachIndexed { i, slot ->
                    AdminItemRow(title = slot.model.ifBlank { "?" }, detail = "$referenceTitle · ${slot.provider}", icon = Lucide.Cpu) {
                        IconButton(Lucide.Pencil, contentDescription = slot.model, onClick = {
                            forms.open(slotForm(referenceTitle, slot) { s -> saveMoa(config.with(preset.withReference(i, s))) })
                        })
                        IconButton(Lucide.Trash2, contentDescription = slot.model, onClick = {
                            saveMoa(config.with(preset.copy(references = preset.references.filterIndexed { j, _ -> j != i })))
                        })
                    }
                }
                AdminItemRow(title = preset.aggregator.model.ifBlank { "?" }, detail = "$aggregatorTitle · ${preset.aggregator.provider}", icon = Lucide.Cpu) {
                    IconButton(Lucide.Pencil, contentDescription = preset.aggregator.model, onClick = {
                        forms.open(slotForm(aggregatorTitle, preset.aggregator) { s -> saveMoa(config.with(preset.copy(aggregator = s))) })
                    })
                }
                ActionRow(addTitle, Lucide.Plus) {
                    forms.open(slotForm(addTitle, null) { s -> saveMoa(config.with(preset.copy(references = preset.references + s))) })
                }
            }
        }
    }

    Section(stringResource(Res.string.models_usage_caps_section)) {
        AdminHint(stringResource(Res.string.models_usage_caps_intro))
        val shown = (overrides + listOfNotNull(
            ModelCapabilityOverride(defaultProvider, defaultModel).takeIf { defaultModel.isNotBlank() && overrides.none { o -> o.provider == defaultProvider && o.model == defaultModel } },
        ))
        for (entry in shown) {
            Divider()
            AdminItemRow(title = entry.model, detail = entry.provider, icon = Lucide.Eye)
            for (capability in ModelCapability.entries) {
                val value = when (capability) {
                    ModelCapability.Vision -> entry.vision
                    ModelCapability.Tools -> entry.tools
                    ModelCapability.Reasoning -> entry.reasoning
                }
                SwitchRow(
                    title = capabilityName(capability),
                    detail = if (value == null) stringResource(Res.string.models_usage_caps_catalog) else null,
                    checked = value == true,
                    onCheckedChange = { on ->
                        scope.launch {
                            val result = api.setCapability(gateway, profile, entry.provider, entry.model, capability, on)
                            problem = if (result is ApiResult.Success) null else result.errorMessage.orEmpty()
                            revision++
                        }
                    },
                )
            }
        }
        ActionRow(stringResource(Res.string.models_usage_caps_add), Lucide.Plus) {
            forms.open(
                AdminForm(
                    providerLabel, null,
                    listOf(AdminField("provider", providerLabel, initial = defaultProvider), AdminField("model", modelLabel)),
                    saveLabel,
                ) { fields ->
                    val provider = fields["provider"].orEmpty().trim()
                    val model = fields["model"].orEmpty().trim()
                    if (provider.isNotEmpty() && model.isNotEmpty()) scope.launch {
                        // Declared by its first switch: pictures, the one Hermes otherwise routes around a custom model.
                        api.setCapability(gateway, profile, provider, model, ModelCapability.Vision, true)
                        revision++
                    }
                },
            )
        }
    }
    AdminFormDialog(forms.form, onDismiss = forms::dismiss)
}

private fun MoaPreset.withReference(index: Int, slot: MoaSlot) = copy(references = references.mapIndexed { i, s -> if (i == index) slot else s })

@Composable
private fun capabilityName(capability: ModelCapability): String = stringResource(
    when (capability) {
        ModelCapability.Vision -> Res.string.models_usage_cap_vision
        ModelCapability.Tools -> Res.string.models_usage_cap_tools
        ModelCapability.Reasoning -> Res.string.models_usage_cap_reasoning
    },
)
