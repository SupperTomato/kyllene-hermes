package dev.hermeskotlin.ui.skilltools

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.skilltools.SkillAnswers
import dev.hermeskotlin.core.skilltools.SkillDraft
import dev.hermeskotlin.core.skilltools.SkillsExtrasApi
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminViewModel
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Guided skill authoring: the answers are drafted into a SKILL.md, shown, and saved only on the user's yes. */
data class SkillAuthoringState(
    /** The SKILL.md built from the answers, shown for review; null while still answering. */
    val draft: String? = null,
    val answers: SkillAnswers? = null,
    /** The skill was saved and read back as drafted. */
    val savedName: String? = null,
)

class SkillAuthoringViewModel(private val api: SkillsExtrasApi, diagnostics: DiagnosticsLog?) : AdminViewModel(diagnostics) {
    private val _state = MutableStateFlow(SkillAuthoringState())
    val state: StateFlow<SkillAuthoringState> = _state.asStateFlow()

    var onSaved: () -> Unit = {}

    override fun reset() {
        _state.value = SkillAuthoringState()
    }

    override fun refresh() = Unit

    /** Drafts the SKILL.md when [answers] pass the checks; the form shows their problems otherwise. */
    fun review(answers: SkillAnswers): Boolean {
        if (SkillDraft.problems(answers).isNotEmpty()) return false
        val clean = SkillDraft.clean(answers)
        _state.value = SkillAuthoringState(draft = SkillDraft.build(clean), answers = clean)
        return true
    }

    fun backToForm() = _state.update { it.copy(draft = null) }

    /**
     * Saves the reviewed draft through the gateway's skill writer, then reads the installed SKILL.md back: a save is
     * only reported once the gateway holds exactly what was shown.
     */
    fun save() {
        val answers = _state.value.answers ?: return
        // Built again from the answers, so what is saved is what the checks passed, not anything else in the state.
        val draft = SkillDraft.build(answers)
        if (draft != _state.value.draft || SkillDraft.problems(answers).isNotEmpty()) return
        act("save", { url, p ->
            when (val created = api.create(url, p, answers.name, draft, CATEGORY)) {
                is ApiResult.Success -> api.content(url, p, answers.name)
                else -> @Suppress("UNCHECKED_CAST") (created as ApiResult<Nothing>)
            }
        }) { saved ->
            if (SkillDraft.sameContent(draft, saved.content)) {
                _state.update { it.copy(savedName = answers.name) }
                notify(AdminNotice(res = Res.string.st3_teach_saved, args = listOf(answers.name)))
                onSaved()
            } else {
                notify(AdminNotice(res = Res.string.st3_teach_mismatch, args = listOf(answers.name), error = true))
            }
        }
    }

    companion object {
        /** Where taught skills are filed in the skills folder. */
        const val CATEGORY = "taught"
    }
}
