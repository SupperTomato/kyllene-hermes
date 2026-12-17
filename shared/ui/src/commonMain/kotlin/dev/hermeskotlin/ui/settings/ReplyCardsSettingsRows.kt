package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.ChartColumn
import com.composables.icons.lucide.FileDiff
import com.composables.icons.lucide.GitPullRequest
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Workflow
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.ReplyCardsSettings
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Chat, cards and widgets in replies (round 3, reply-cards): reply choices, drawn diagrams and charts, video
 * cards, files changed, the folded memory context, the pull-request card and the task flow. Each row starts with its divider.
 */
@Composable
internal fun ReplyCardsSettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val r = settings.replyCards
    fun set(change: (ReplyCardsSettings) -> ReplyCardsSettings) = onUpdate { it.copy(replyCards = change(it.replyCards)) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_choices),
        detail = stringResource(Res.string.rcards_settings_choices_detail),
        checked = r.replyChoices,
        onCheckedChange = { on -> set { it.copy(replyChoices = on) } },
        icon = Lucide.ListChecks,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_fences),
        detail = stringResource(Res.string.rcards_settings_fences_detail),
        checked = r.drawnFences,
        onCheckedChange = { on -> set { it.copy(drawnFences = on) } },
        icon = Lucide.ChartColumn,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_video),
        detail = stringResource(Res.string.rcards_settings_video_detail),
        checked = r.videoCards,
        onCheckedChange = { on -> set { it.copy(videoCards = on) } },
        icon = Lucide.Play,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_files),
        detail = stringResource(Res.string.rcards_settings_files_detail),
        checked = r.filesChanged,
        onCheckedChange = { on -> set { it.copy(filesChanged = on) } },
        icon = Lucide.FileDiff,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_memory),
        detail = stringResource(Res.string.rcards_settings_memory_detail),
        checked = r.foldMemoryContext,
        onCheckedChange = { on -> set { it.copy(foldMemoryContext = on) } },
        icon = Lucide.Brain,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_pr),
        detail = stringResource(Res.string.rcards_settings_pr_detail),
        checked = r.pullRequestCard,
        onCheckedChange = { on -> set { it.copy(pullRequestCard = on) } },
        icon = Lucide.GitPullRequest,
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.rcards_settings_flow),
        detail = stringResource(Res.string.rcards_settings_flow_detail),
        checked = r.taskFlow,
        onCheckedChange = { on -> set { it.copy(taskFlow = on) } },
        icon = Lucide.Workflow,
    )
}
