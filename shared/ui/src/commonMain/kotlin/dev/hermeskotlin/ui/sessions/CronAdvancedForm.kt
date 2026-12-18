package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.cron.CronAdvanced
import dev.hermeskotlin.core.cron.CronAdvancedProblem
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.CronMonitorMode
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.SwitchRow
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.heightIn
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.caption
import dev.hermeskotlin.designsystem.textTertiary

/**
 * The job form's Advanced section (ported from Conduit's job editor): a pre-run script, or a script-only job
 * with no agent, a change monitor that skips runs while a script's or a page's output stays the same, the
 * skills to load, and whether each run sees the last one's output. Text fields are kept here as the form's
 * own three are on the view model; [snapshot] is what they say now.
 */
class CronAdvancedForm {
    val script = TextFieldState()
    val skills = TextFieldState()
    val monitorScript = TextFieldState()
    val monitorUrl = TextFieldState()
    var runsAgent by mutableStateOf(true)
    var continuity by mutableStateOf(false)
    var monitorMode by mutableStateOf(CronMonitorMode.None)
    var expanded by mutableStateOf(false)

    /** Other jobs whose output joins this one's runs: kept as they were, since the form doesn't show them. */
    private var otherContext: List<String> = emptyList()

    /** What the form opened with, to send an edit only what changed. */
    var opened: CronAdvanced = CronAdvanced()
        private set

    /** Fills the form from [job], or empties it for a new one; it opens when any field is in use. */
    fun load(job: CronJob?) {
        val fields = job?.let(CronAdvanced::of) ?: CronAdvanced()
        opened = fields
        script.setTextAndPlaceCursorAtEnd(fields.script)
        skills.setTextAndPlaceCursorAtEnd(fields.skills.joinToString(", "))
        monitorScript.setTextAndPlaceCursorAtEnd(fields.monitorScript)
        monitorUrl.setTextAndPlaceCursorAtEnd(fields.monitorUrl)
        runsAgent = fields.runsAgent
        continuity = fields.continuity
        monitorMode = fields.monitorMode
        otherContext = fields.otherContext
        expanded = fields.inUse
    }

    fun snapshot(): CronAdvanced = CronAdvanced(
        script = script.text.toString().trim(),
        runsAgent = runsAgent,
        skills = CronAdvanced.parseSkills(skills.text.toString()),
        continuity = continuity,
        otherContext = otherContext,
        monitorMode = monitorMode,
        monitorScript = monitorScript.text.toString().trim(),
        monitorUrl = monitorUrl.text.toString().trim(),
    )
}

/** The words for a problem the advanced fields have, for the form's error line. */
internal fun CronAdvancedProblem.message(): StringResource = when (this) {
    CronAdvancedProblem.ScriptOnlyNeedsScript -> Res.string.af2_cron_needs_script
    CronAdvancedProblem.NeedsPrompt -> Res.string.sessions_job_needs_prompt
    CronAdvancedProblem.MonitorNeedsScript -> Res.string.af2_cron_monitor_needs_script
    CronAdvancedProblem.MonitorNeedsUrl -> Res.string.af2_cron_monitor_needs_url
}

/** The Advanced section, folded until opened (open already when the job uses any of it). */
@Composable
internal fun CronAdvancedSection(form: CronAdvancedForm, enabled: Boolean) {
    val title = stringResource(Res.string.af2_cron_advanced)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .handCursor()
                .clickable(role = Role.Button, onClick = { form.expanded = !form.expanded })
                .heightIn(min = 48.dp)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(stringResource(Res.string.luna_scheduled_advanced_detail), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(if (form.expanded) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        }
        if (!form.expanded) return@Column

        TextField(
            state = form.script,
            label = stringResource(Res.string.af2_cron_script),
            placeholder = "check_inbox.py",
            supportingText = stringResource(if (form.runsAgent) Res.string.af2_cron_script_hint else Res.string.af2_cron_script_only_hint),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        )
        SwitchRow(
            stringResource(Res.string.af2_cron_runs_agent),
            stringResource(if (form.runsAgent) Res.string.af2_cron_runs_agent_on else Res.string.af2_cron_runs_agent_off),
            form.runsAgent,
            { form.runsAgent = it },
            enabled = enabled,
        )

        if (form.runsAgent) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.af2_cron_monitor), style = Theme[typography][label], color = Theme[colors][textSecondary])
                val off = stringResource(Res.string.af2_cron_monitor_off)
                val viaScript = stringResource(Res.string.af2_cron_monitor_script)
                val viaUrl = stringResource(Res.string.af2_cron_monitor_url)
                SegmentedControl(
                    options = CronMonitorMode.entries.toList(),
                    selected = form.monitorMode,
                    onSelect = { form.monitorMode = it },
                    optionLabel = {
                        when (it) {
                            CronMonitorMode.None -> off
                            CronMonitorMode.Script -> viaScript
                            CronMonitorMode.Url -> viaUrl
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                )
                when (form.monitorMode) {
                    CronMonitorMode.None -> Unit
                    CronMonitorMode.Script -> TextField(
                        state = form.monitorScript,
                        placeholder = "watch_prices.py",
                        supportingText = stringResource(Res.string.af2_cron_monitor_hint),
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    )
                    CronMonitorMode.Url -> TextField(
                        state = form.monitorUrl,
                        placeholder = "https://example.com/status",
                        supportingText = stringResource(Res.string.af2_cron_monitor_hint),
                        enabled = enabled,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                    )
                }
            }
            TextField(
                state = form.skills,
                label = stringResource(Res.string.af2_cron_skills),
                placeholder = "competitor-news-monitor",
                supportingText = stringResource(Res.string.af2_cron_skills_hint),
                enabled = enabled,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            )
            SwitchRow(
                stringResource(Res.string.af2_cron_continuity),
                stringResource(Res.string.af2_cron_continuity_hint),
                form.continuity,
                { form.continuity = it },
                enabled = enabled,
            )
        }
    }
}
