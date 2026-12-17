package dev.hermeskotlin.ui.skilltools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.skilltools.SkillAnswerField
import dev.hermeskotlin.core.skilltools.SkillAnswers
import dev.hermeskotlin.core.skilltools.SkillDraft
import dev.hermeskotlin.core.skilltools.SkillProblemKind
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** Guided authoring: four questions, the drafted SKILL.md to review, then Save on a yes. */
@Composable
internal fun TeachSkillPage(gateway: SavedGateway, profile: String?, onBack: () -> Unit, onSaved: () -> Unit) {
    val model: SkillAuthoringViewModel = koinViewModel(key = "st3-teach-${profile ?: "default"}")
    LaunchedEffect(gateway, profile) {
        model.onSaved = onSaved
        model.bind(gateway.gatewayUrl, profile)
    }
    DisposableEffect(model) { onDispose { model.unbind() } }
    AdminSessionExpiry(model, onBack)
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val confirm = rememberAdminConfirm()
    // Kept across Review and Back to the form; nothing typed is kept once the page closes.
    val name = remember { TextFieldState() }
    val whenToUse = remember { TextFieldState() }
    val steps = remember { TextFieldState() }
    val doneWhen = remember { TextFieldState() }
    val askWhen = remember { TextFieldState() }
    var tried by remember { mutableStateOf(false) }
    fun answers() = SkillAnswers(name.text.toString(), whenToUse.text.toString(), SkillDraft.stepsFromLines(steps.text.toString()), doneWhen.text.toString(), askWhen.text.toString())
    val problems = if (tried) SkillDraft.problems(answers()) else emptyList()
    fun problemFor(field: (SkillAnswerField) -> Boolean): SkillProblemKind? = problems.firstOrNull { field(it.field) }?.kind
    AdminScaffold(stringResource(Res.string.st3_teach_title), onBack, subtitle = profile) {
        val draft = state.draft
        when {
            state.savedName != null -> {
                AdminHint(stringResource(Res.string.st3_teach_saved_hint, state.savedName!!))
                AdminNoticeLine(notice)
                AdminButtons { Button(stringResource(Res.string.st3_done), onClick = onBack, size = ButtonSize.Small) }
            }
            draft == null -> {
                AdminHint(stringResource(Res.string.st3_teach_intro))
                Section(stringResource(Res.string.st3_teach_questions)) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        TextField(name, label = stringResource(Res.string.st3_teach_name), placeholder = "weekly-report", supportingText = stringResource(Res.string.st3_teach_name_hint), error = problemFor { it == SkillAnswerField.Name }?.let { problemText(it) })
                        TextField(whenToUse, label = stringResource(Res.string.st3_teach_when), placeholder = stringResource(Res.string.st3_teach_when_example), singleLine = false, maxLines = 5, error = problemFor { it == SkillAnswerField.WhenToUse }?.let { problemText(it) })
                        val stepProblem = problems.firstOrNull { it.field is SkillAnswerField.Step }
                        TextField(
                            steps,
                            label = stringResource(Res.string.st3_teach_steps),
                            placeholder = stringResource(Res.string.st3_teach_steps_example),
                            supportingText = stringResource(Res.string.st3_teach_steps_hint),
                            singleLine = false,
                            maxLines = 12,
                            error = stepProblem?.let { p -> stringResource(Res.string.st3_teach_step_problem, (p.field as SkillAnswerField.Step).number, problemText(p.kind)) },
                        )
                        TextField(doneWhen, label = stringResource(Res.string.st3_teach_done), placeholder = stringResource(Res.string.st3_teach_done_example), singleLine = false, maxLines = 4, error = problemFor { it == SkillAnswerField.DoneWhen }?.let { problemText(it) })
                        TextField(askWhen, label = stringResource(Res.string.st3_teach_ask), placeholder = stringResource(Res.string.st3_teach_ask_example), singleLine = false, maxLines = 4, error = problemFor { it == SkillAnswerField.AskWhen }?.let { problemText(it) })
                    }
                }
                AdminButtons {
                    Button(stringResource(Res.string.st3_teach_review), onClick = {
                        tried = true
                        if (name.text.isBlank()) SkillDraft.suggestName(whenToUse.text.toString().take(40)).takeIf { it.isNotEmpty() }?.let { s -> name.edit { replace(0, length, s) } }
                        model.review(answers())
                    }, size = ButtonSize.Small, leadingIcon = Lucide.BookOpen)
                }
            }
            else -> {
                AdminHint(stringResource(Res.string.st3_teach_review_hint))
                Section(stringResource(Res.string.st3_teach_draft)) { AdminOutput(draft.lines()) }
                AdminNoticeLine(notice)
                val saveAsk = AdminAsk(
                    stringResource(Res.string.st3_teach_save),
                    if (profile != null) stringResource(Res.string.st3_teach_save_ask_profile, state.answers?.name.orEmpty(), profile) else stringResource(Res.string.st3_teach_save_ask, state.answers?.name.orEmpty()),
                    stringResource(Res.string.st3_teach_save),
                ) { model.save() }
                AdminButtons {
                    Button(stringResource(Res.string.st3_teach_edit), onClick = model::backToForm, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                    Button(stringResource(Res.string.st3_teach_save), onClick = { confirm.ask(saveAsk) }, size = ButtonSize.Small, loading = busy == "save", enabled = busy == null)
                }
            }
        }
    }
    AdminConfirmDialog(confirm)
    DisposableEffect(Unit) { onDispose { listOf(name, whenToUse, steps, doneWhen, askWhen).forEach { it.clearText() } } }
}

@Composable
private fun problemText(kind: SkillProblemKind): String = stringResource(
    when (kind) {
        SkillProblemKind.Missing -> Res.string.st3_teach_missing
        SkillProblemKind.BadName -> Res.string.st3_teach_bad_name
        SkillProblemKind.Secret -> Res.string.st3_teach_secret
        SkillProblemKind.RawValue -> Res.string.st3_teach_raw_value
        SkillProblemKind.TooLong -> Res.string.st3_teach_too_long
    },
)
