package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.skilltools.BundleProblem
import dev.hermeskotlin.core.skilltools.SkillBundle
import dev.hermeskotlin.core.skilltools.SkillBundlesApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.ActionRow
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Skill bundles: each `/command` with its skills and Delete, and New bundle with the skills to tick. */
@Composable
internal fun BundlesPage(gateway: SavedGateway, profile: String?, onBack: () -> Unit) {
    val model: SkillBundlesViewModel = koinViewModel(key = "st3-bundles-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) { model.bind(gateway.gatewayUrl, profile) }
    DisposableEffect(model) { onDispose { model.unbind() } }
    AdminSessionExpiry(model, onBack)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    var creating by remember { mutableStateOf(false) }
    val newTitle = stringResource(Res.string.st3_bundle_new)
    val createWord = stringResource(Res.string.st3_bundle_create)
    val createAsk = st3Words(Res.string.st3_bundle_create_ask, 2)
    val createAskProfile = st3Words(Res.string.st3_bundle_create_ask_profile, 3)
    AdminScaffold(stringResource(Res.string.st3_bundles_title), onBack, subtitle = profile, loading = state.bundles == null && state.loadError == null, onRefresh = model::refresh) {
        AdminHint(stringResource(Res.string.st3_bundles_intro))
        AdminNoticeLine(notice)
        val bundles = state.bundles
        if (bundles == null) {
            state.loadError?.let { AdminLoadError(it, model::refresh) }
            return@AdminScaffold
        }
        if (creating) {
            NewBundleSection(state.skills, bundles, busy, onCancel = { creating = false }) { name, skills, description, instruction ->
                val command = "/" + SkillBundlesApi.slugOf(name)
                val list = skills.joinToString(", ")
                val text = if (profile != null) createAskProfile.of(command, list, profile) else createAsk.of(command, list)
                confirm.ask(AdminAsk(newTitle, text, createWord) {
                    model.create(name, skills, description, instruction)
                    creating = false
                })
            }
        }
        Section(stringResource(Res.string.st3_bundles_title)) {
            if (!creating) ActionRow(newTitle, Lucide.Plus) { creating = true }
            if (bundles.isEmpty()) {
                Divider()
                AdminValueRow(stringResource(Res.string.st3_bundles_none), stringResource(Res.string.st3_bundles_none_hint))
            }
            val deleteTitle = stringResource(Res.string.st3_bundle_delete)
            val deleteWord = stringResource(Res.string.common_remove)
            for (bundle in bundles) {
                Divider()
                val ask = AdminAsk(deleteTitle, stringResource(Res.string.st3_bundle_delete_ask, "/" + bundle.slug), deleteWord, destructive = true) { model.delete(bundle) }
                AdminItemRow(
                    title = "/" + bundle.slug,
                    detail = bundle.description.ifBlank { null },
                    icon = Lucide.Layers,
                    extra = bundle.skills.joinToString(", ").ifBlank { null },
                ) {
                    IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.st3_bundle_delete_named, "/" + bundle.slug), onClick = { confirm.ask(ask) }, enabled = busy == null)
                }
            }
        }
    }
    AdminConfirmDialog(confirm)
}

@Composable
private fun NewBundleSection(
    skills: List<String>,
    existing: List<SkillBundle>,
    busy: String?,
    onCancel: () -> Unit,
    onCreate: (String, List<String>, String, String) -> Unit,
) {
    val name = remember { TextFieldState() }
    val description = remember { TextFieldState() }
    val instruction = remember { TextFieldState() }
    val picked = remember { mutableStateListOf<String>() }
    var tried by remember { mutableStateOf(false) }
    val problems = if (tried) SkillBundlesApi.problems(name.text.toString(), picked, existing, skills.toSet()) else emptyList()
    Section(stringResource(Res.string.st3_bundle_new)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val slug = SkillBundlesApi.slugOf(name.text.toString())
            TextField(
                name,
                label = stringResource(Res.string.st3_bundle_name),
                placeholder = "research",
                supportingText = if (slug.isNotEmpty()) stringResource(Res.string.st3_bundle_command, "/$slug") else null,
                error = problems.firstOrNull { it != BundleProblem.NoSkills }?.let { bundleProblemText(it) },
            )
            TextField(description, label = stringResource(Res.string.st3_bundle_description), singleLine = false, maxLines = 3)
            TextField(instruction, label = stringResource(Res.string.st3_bundle_instruction), supportingText = stringResource(Res.string.st3_bundle_instruction_hint), singleLine = false, maxLines = 4)
            Text(
                pluralStringResource(Res.plurals.st3_bundle_pick, picked.size, picked.size),
                style = Theme[typography][bodySmall],
                color = if (BundleProblem.NoSkills in problems) Theme[colors][danger] else Theme[colors][textSecondary],
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (skill in skills) Chip(skill, selected = skill in picked, onClick = { if (skill in picked) picked.remove(skill) else picked.add(skill) })
            }
        }
        AdminButtons {
            Button(stringResource(Res.string.common_cancel), onClick = onCancel, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
            Button(stringResource(Res.string.st3_bundle_create), onClick = {
                tried = true
                if (SkillBundlesApi.problems(name.text.toString(), picked, existing, skills.toSet()).isEmpty()) {
                    onCreate(name.text.toString().trim(), picked.toList(), description.text.toString(), instruction.text.toString())
                }
            }, size = ButtonSize.Small, loading = busy == "create", enabled = busy == null)
        }
    }
}

@Composable
private fun bundleProblemText(p: BundleProblem): String = stringResource(
    when (p) {
        BundleProblem.NoName -> Res.string.st3_bundle_no_name
        BundleProblem.BadName -> Res.string.st3_bundle_bad_name
        BundleProblem.ReservedName -> Res.string.st3_bundle_reserved
        BundleProblem.Taken -> Res.string.st3_bundle_taken
        BundleProblem.NoSkills -> Res.string.st3_bundle_no_skills
    },
)
