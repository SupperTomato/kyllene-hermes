package dev.hermeskotlin.ui.sessions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.cron.CronJobDraft
import dev.hermeskotlin.core.cron.Ops4CatchUp
import dev.hermeskotlin.core.cron.Ops4CronTiming
import dev.hermeskotlin.core.cron.Ops4CronTimingProblem
import dev.hermeskotlin.core.cron.ops4DeviceTimeZone
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.serialization.json.JsonElement
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The job form's "Time zone and missed runs" section (ported from Wing's job editor): the job's own time zone, how
 * many minutes late a missed run may still start, and whether runs missed beyond that run once or are skipped.
 * Nothing is sent until Save; an edit sends only what changed ([changes]).
 */
class Ops4CronTimingForm {
    val timezone = TextFieldState()
    val grace = TextFieldState()
    var catchUp by mutableStateOf(Ops4CatchUp.Default)
    var expanded by mutableStateOf(false)

    /** What the form opened with. */
    var opened: Ops4CronTiming = Ops4CronTiming()
        private set

    fun load(job: CronJob?) {
        val fields = job?.let(Ops4CronTiming::of) ?: Ops4CronTiming()
        opened = fields
        timezone.setTextAndPlaceCursorAtEnd(fields.timezone)
        grace.setTextAndPlaceCursorAtEnd(fields.graceMinutes?.toString().orEmpty())
        catchUp = fields.catchUp
        expanded = fields.inUse
    }

    /** The fields now; minutes that aren't a number read as the default (and [problem] says so). */
    fun snapshot(): Ops4CronTiming = Ops4CronTiming(
        timezone = timezone.text.toString().trim(),
        graceMinutes = Ops4CronTiming.parseGrace(grace.text.toString()).getOrNull(),
        catchUp = catchUp,
    )

    fun problem(): Ops4CronTimingProblem? =
        if (Ops4CronTiming.parseGrace(grace.text.toString()).isFailure) Ops4CronTimingProblem.GraceOutOfRange else snapshot().problem()

    fun applyTo(draft: CronJobDraft): CronJobDraft = snapshot().applyTo(draft)

    fun changes(): Map<String, JsonElement> = snapshot().changes(opened)

    /** What the form says, to tell whether leaving it drops changes. */
    fun formKey(): String = listOf(timezone.text.toString(), grace.text.toString(), catchUp.name).joinToString("\u0000")
}

internal fun Ops4CronTimingProblem.message(): StringResource = when (this) {
    Ops4CronTimingProblem.GraceOutOfRange -> Res.string.ops4_cron_grace_range
    Ops4CronTimingProblem.ZoneName -> Res.string.ops4_cron_zone_name
}

/** The section, folded until opened (open already when the job sets any of it). */
@Composable
internal fun Ops4CronTimingSection(form: Ops4CronTimingForm, enabled: Boolean) {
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
                Text(stringResource(Res.string.ops4_cron_timing), style = Theme[typography][body], color = Theme[colors][text])
                Text(stringResource(Res.string.ops4_cron_timing_detail), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(if (form.expanded) Lucide.ChevronDown else Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
        }
        if (!form.expanded) return@Column

        TextField(
            state = form.timezone,
            label = stringResource(Res.string.ops4_cron_zone),
            placeholder = "Europe/Berlin",
            supportingText = stringResource(Res.string.ops4_cron_zone_hint),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
        val device = remember { runCatching { ops4DeviceTimeZone() }.getOrNull()?.takeIf { Ops4CronTiming.looksLikeZone(it) } }
        if (device != null && form.timezone.text.toString().trim() != device) {
            Button(
                stringResource(Res.string.ops4_cron_zone_device, device),
                onClick = { form.timezone.setTextAndPlaceCursorAtEnd(device) },
                variant = ButtonVariant.Outline,
                size = ButtonSize.Small,
                leadingIcon = Lucide.Globe,
                enabled = enabled,
            )
        }
        TextField(
            state = form.grace,
            label = stringResource(Res.string.ops4_cron_grace),
            placeholder = stringResource(Res.string.ops4_cron_default),
            supportingText = stringResource(Res.string.ops4_cron_grace_hint),
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.ops4_cron_catch_up), style = Theme[typography][label], color = Theme[colors][textSecondary])
            val byDefault = stringResource(Res.string.ops4_cron_default)
            val once = stringResource(Res.string.ops4_cron_catch_up_once)
            val skip = stringResource(Res.string.ops4_cron_catch_up_skip)
            SegmentedControl(
                options = Ops4CatchUp.entries.toList(),
                selected = form.catchUp,
                onSelect = { form.catchUp = it },
                optionLabel = {
                    when (it) {
                        Ops4CatchUp.Default -> byDefault
                        Ops4CatchUp.RunOnce -> once
                        Ops4CatchUp.Skip -> skip
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
            )
            Text(stringResource(Res.string.ops4_cron_catch_up_hint), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        }
    }
}

/** The job page's line for these fields: "Europe/Berlin · starts up to 30 min late · missed runs skipped"; nothing when all follow the defaults. */
@Composable
internal fun Ops4CronTimingLine(job: CronJob) {
    val timing = remember(job) { Ops4CronTiming.of(job) }
    if (!timing.inUse) return
    val parts = listOfNotNull(
        timing.timezone.takeIf { it.isNotBlank() },
        timing.graceMinutes?.let { if (it == 0) stringResource(Res.string.ops4_cron_never_late) else stringResource(Res.string.ops4_cron_late_by, it) },
        when (timing.catchUp) {
            Ops4CatchUp.Default -> null
            Ops4CatchUp.RunOnce -> stringResource(Res.string.ops4_cron_missed_once)
            Ops4CatchUp.Skip -> stringResource(Res.string.ops4_cron_missed_skip)
        },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        UnstyledIcon(Lucide.Globe, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(13.dp))
        Text(parts.joinToString(" · "), style = Theme[typography][bodySmall].copy(fontSize = 12.5.sp), color = Theme[colors][textTertiary])
    }
}
