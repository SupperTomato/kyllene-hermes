package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.GraduationCap
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.agents4.LearnedSkill
import dev.hermeskotlin.core.agents4.LearnedSkillChange
import dev.hermeskotlin.core.agents4.LearnedSkills
import dev.hermeskotlin.core.agents4.LearnedSkillsApi
import dev.hermeskotlin.core.agents4.learnedEpochSeconds
import dev.hermeskotlin.core.chat.CheckpointDiff
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.AdminHint
import dev.hermeskotlin.ui.admin.AdminLoadError
import dev.hermeskotlin.ui.admin.AdminLoading
import dev.hermeskotlin.ui.admin.AdminNotice
import dev.hermeskotlin.ui.admin.AdminScaffold
import dev.hermeskotlin.ui.admin.LunaHermesNotice
import dev.hermeskotlin.ui.admin.LunaHermesStat
import dev.hermeskotlin.ui.admin.LunaHermesTone
import dev.hermeskotlin.ui.chat.DiffText
import dev.hermeskotlin.ui.chat.Well
import dev.hermeskotlin.ui.components.relativeTime
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.settings.Divider
import dev.hermeskotlin.ui.settings.Section
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** Where the page's read stands. */
internal sealed interface LearnedLoad {
    data object Loading : LearnedLoad
    data class Ready(val learned: LearnedSkills) : LearnedLoad
    data class Failed(val why: String) : LearnedLoad
}

/**
 * Learned this week: the skills Hermes created on its own and the ones it improved in the last seven days, with a
 * headline count and each improved skill's changes as diffs. Read once as the page opens (and on Refresh).
 */
@Composable
internal fun LearnedThisWeekPage(gateway: GatewayUrl, profile: String?, onBack: () -> Unit) {
    val api = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<LearnedSkillsApi>() }.getOrNull() }
    var load by remember { mutableStateOf<LearnedLoad>(LearnedLoad.Loading) }
    var reads by remember { mutableIntStateOf(0) }
    LaunchedEffect(gateway, profile, reads) {
        load = LearnedLoad.Loading
        load = when (val got = api?.week(gateway, profile, nowEpochSeconds = kotlin.time.Clock.System.now().epochSeconds)) {
            is ApiResult.Success -> LearnedLoad.Ready(got.value)
            is ApiResult.Failed -> LearnedLoad.Failed(got.message)
            is ApiResult.Unavailable -> LearnedLoad.Failed(got.message)
            null -> LearnedLoad.Failed("")
            else -> LearnedLoad.Failed(got.toString())
        }
    }
    LearnedThisWeekView(load, profile, onBack = onBack, onRefresh = { reads++ })
}

/** The page as drawn, apart from its read, so snapshots can draw it from sample data. */
@Composable
internal fun LearnedThisWeekView(load: LearnedLoad, profile: String?, onBack: () -> Unit, onRefresh: () -> Unit, open: String? = null) {
    AdminScaffold(stringResource(Res.string.ag4_learned_title), onBack, subtitle = profile, loading = load is LearnedLoad.Loading, onRefresh = onRefresh) {
        when (load) {
            LearnedLoad.Loading -> AdminLoading()
            is LearnedLoad.Failed -> AdminLoadError(AdminNotice(raw = load.why, error = true), onRefresh)
            is LearnedLoad.Ready -> LearnedBody(load.learned, open)
        }
    }
}

@Composable
private fun LearnedBody(learned: LearnedSkills, open: String?) {
    var expanded by remember { mutableStateOf(open) }
    LunaHermesStat(
        value = learned.count.toString(),
        caption = stringResource(Res.string.ag4_learned_headline),
        big = true,
        modifier = Modifier.padding(horizontal = 14.dp),
    )
    if (!learned.fromPlugin) {
        LunaHermesNotice(Lucide.Info, stringResource(Res.string.ag4_learned_needs_plugin), LunaHermesTone.Info)
    } else if (learned.ledgerOff) {
        LunaHermesNotice(Lucide.Info, stringResource(Res.string.ag4_learned_ledger_off), LunaHermesTone.Info)
    }
    if (learned.count == 0) {
        AdminHint(stringResource(Res.string.ag4_learned_none))
        return
    }
    if (learned.created.isNotEmpty()) {
        Section(stringResource(Res.string.ag4_learned_new)) {
            learned.created.forEachIndexed { i, skill ->
                if (i > 0) Divider()
                SkillRow(skill, learned.changesOf(skill.name), expanded == skill.name, onToggle = { expanded = if (expanded == skill.name) null else skill.name })
            }
        }
    }
    if (learned.improved.isNotEmpty()) {
        Section(stringResource(if (learned.fromPlugin) Res.string.ag4_learned_improved else Res.string.ag4_learned_active)) {
            learned.improved.forEachIndexed { i, skill ->
                if (i > 0) Divider()
                SkillRow(skill, learned.changesOf(skill.name), expanded == skill.name, onToggle = { expanded = if (expanded == skill.name) null else skill.name })
            }
        }
    }
}

@Composable
private fun SkillRow(skill: LearnedSkill, changes: List<LearnedSkillChange>, expanded: Boolean, onToggle: () -> Unit) {
    val opens = changes.any { it.diff.isNotBlank() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (opens) Modifier.handCursor().clickable(role = Role.Button, onClick = onToggle) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TintedIcon(if (skill.new) Lucide.Sparkles else Lucide.GraduationCap, Theme[colors][if (skill.new) tintMint else tintLilac], size = TintedIconSize.Small)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(skill.name, style = Theme[typography][body].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(skillFacts(skill), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (opens) {
                UnstyledIcon(
                    if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = stringResource(if (expanded) Res.string.ag4_learned_hide_changes else Res.string.ag4_learned_show_changes),
                    tint = Theme[colors][textTertiary],
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (expanded && opens) {
            changes.filter { it.diff.isNotBlank() }.forEach { change ->
                Text(
                    changeLine(change),
                    style = Theme[typography][caption],
                    color = Theme[colors][textSecondary],
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 4.dp),
                )
                Well { DiffText(CheckpointDiff(diff = change.diff)) }
            }
        }
    }
}

@Composable
private fun skillFacts(skill: LearnedSkill): String {
    val parts = mutableListOf<String>()
    if (skill.new) {
        parts += stringResource(if (skill.createdBy == "learn") Res.string.ag4_learned_taught else Res.string.ag4_learned_made)
        learnedEpochSeconds(skill.createdAt)?.let { parts += relativeTime(it.toDouble()) }
    }
    if (skill.patchCount > 0) {
        parts += stringResource(Res.string.ag4_learned_patched, skill.patchCount)
        if (!skill.new) learnedEpochSeconds(skill.lastPatchedAt)?.let { parts += relativeTime(it.toDouble()) }
    }
    parts += stringResource(Res.string.ag4_learned_used, skill.useCount)
    return parts.filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun changeLine(change: LearnedSkillChange): String {
    val who = when (change.actor) {
        "agent" -> stringResource(Res.string.ag4_learned_by_hermes)
        "curator" -> stringResource(Res.string.ag4_learned_by_curator)
        "user" -> stringResource(Res.string.ag4_learned_by_you)
        else -> change.actor.orEmpty()
    }
    val time = learnedEpochSeconds(change.ts)?.let { relativeTime(it.toDouble()) }.orEmpty()
    return listOf(change.action.orEmpty(), who, time).filter { it.isNotBlank() }.joinToString(" · ") +
        if (change.truncated) " · " + stringResource(Res.string.ag4_learned_cut) else ""
}

/** "Learned this week" beside Teach and Bundles on the Skills page: opens the page. */
@Composable
fun LearnedThisWeekButton(gateway: GatewayUrl, profile: String?) {
    Button(
        stringResource(Res.string.ag4_learned_title),
        onClick = { Agents4Pages.open(Agents4Page.Learned(gateway, profile)) },
        variant = ButtonVariant.Secondary,
        size = ButtonSize.Small,
        leadingIcon = Lucide.GraduationCap,
    )
}
