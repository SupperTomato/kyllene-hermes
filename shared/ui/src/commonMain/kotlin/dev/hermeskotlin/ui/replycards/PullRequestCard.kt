package dev.hermeskotlin.ui.replycards

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import dev.hermeskotlin.designsystem.components.handCursor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleDashed
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.GitMerge
import com.composables.icons.lucide.GitPullRequest
import com.composables.icons.lucide.GitPullRequestClosed
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.replycards.ChatPullRequest
import dev.hermeskotlin.core.replycards.PullRequestStatus
import dev.hermeskotlin.core.replycards.ReplyCardsPrApi
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.proactive.LocalProactiveChat
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** How often the card reads the pull request again while its chat is on screen. */
private const val PR_REFRESH_MS = 90_000L

/**
 * A coding chat's pull request, under its newest reply (Settings › Chat › Pull-request card; off by default): state,
 * repo · branch → base, checks (with the kyllene-reply-cards plugin) and size, Open on GitHub, Ask the bot to fix the
 * checks or to merge (each a confirm that says it starts a paid turn, merge with a risk warning; or Put in composer),
 * a manual Closed mark, and the chat's other open pull requests. Read only while the chat is on screen and the app in
 * front, never in the background.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PullRequestCard(last: Boolean) {
    if (!last || !LocalAppSettings.current.replyCards.pullRequestCard) return
    val host = LocalReplyCardsHost.current ?: return
    val folder = host.workingFolder ?: return
    val chat = LocalProactiveChat.current ?: return
    val api = remember { runCatching { org.koin.mp.KoinPlatform.getKoinOrNull()?.getOrNull<ReplyCardsPrApi>() }.getOrNull() } ?: return
    var status by remember(chat.gateway, folder) { mutableStateOf<PullRequestStatus?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chat.gateway, folder, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                status = api.status(chat.gateway, folder)
                delay(PR_REFRESH_MS)
            }
        }
    }
    var closedMark by rememberSaveable(chat.sessionId) { mutableStateOf(-1) }
    when (val s = status) {
        null, is PullRequestStatus.NoPullRequest, PullRequestStatus.NotARepository, is PullRequestStatus.Failed -> return
        PullRequestStatus.GitHubNotReady -> return Missing(stringResource(Res.string.rcards_pr_gh_missing))
        PullRequestStatus.Unsupported -> return Missing(stringResource(Res.string.rcards_pr_unsupported))
        is PullRequestStatus.Found -> if (s.pr.number != closedMark) PullRequestView(s, host, chat.bot, onClosed = { closedMark = s.pr.number })
    }
}

@Composable
private fun Missing(words: String) {
    Text(words, style = Theme[typography][caption], color = Theme[colors][textTertiary])
}

private enum class PrAsk { Fix, Merge }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PullRequestView(found: PullRequestStatus.Found, host: ReplyCardsHost, bot: String?, onClosed: () -> Unit) {
    val pr = found.pr
    val uris = LocalUriHandler.current
    var asking by remember { mutableStateOf<PrAsk?>(null) }
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    val botName = bot ?: stringResource(Res.string.rcards_pr_the_bot)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, Theme[colors][stroke], shape).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val (icon, tint, word) = when (pr.state) {
                "merged" -> Triple(Lucide.GitMerge, Theme[colors][accentText], stringResource(Res.string.rcards_pr_merged))
                "closed" -> Triple(Lucide.GitPullRequestClosed, Theme[colors][danger], stringResource(Res.string.rcards_pr_closed))
                "draft" -> Triple(Lucide.GitPullRequest, Theme[colors][textTertiary], stringResource(Res.string.rcards_pr_draft))
                else -> Triple(Lucide.GitPullRequest, Theme[colors][success], stringResource(Res.string.rcards_pr_open))
            }
            UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text("$word · #${pr.number}", style = Theme[typography][caption].copy(fontWeight = FontWeight.Medium), color = tint)
            Text(
                listOf(pr.repo, listOf(pr.headRef, pr.baseRef).filter { it.isNotEmpty() }.joinToString(" → ")).filter { it.isNotEmpty() }.joinToString(" · "),
                style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
        if (pr.title.isNotEmpty()) Text(pr.title, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text], maxLines = 2, overflow = TextOverflow.Ellipsis)
        val size = listOfNotNull(
            pr.changedFiles?.let { stringResource(Res.string.rcards_pr_files, it) },
            if (pr.additions != null && pr.deletions != null) "+${pr.additions} −${pr.deletions}" else null,
        )
        if (size.isNotEmpty()) Text(size.joinToString(" · "), style = Theme[typography][caption], color = Theme[colors][textSecondary])
        val checks = pr.checks
        if (checks == null) {
            Text(stringResource(Res.string.rcards_pr_checks_need_plugin), style = Theme[typography][caption], color = Theme[colors][textTertiary])
        } else if (checks.total > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val (icon, tint) = when {
                    checks.failed > 0 -> Lucide.CircleX to Theme[colors][danger]
                    checks.pending > 0 -> Lucide.CircleDashed to Theme[colors][warning]
                    else -> Lucide.CircleCheck to Theme[colors][success]
                }
                UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
                Text(stringResource(Res.string.rcards_pr_checks, checks.passed, checks.failed, checks.pending), style = Theme[typography][caption], color = tint)
            }
            if (checks.failing.isNotEmpty()) Text(checks.failing.joinToString(", "), style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(stringResource(Res.string.rcards_pr_open_github), onClick = { runCatching { uris.openUri(pr.url) } }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.ExternalLink)
            if (pr.open && (checks?.failed ?: 0) > 0) Button(stringResource(Res.string.rcards_pr_ask_fix, botName), onClick = { asking = PrAsk.Fix }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.Wrench)
            if (pr.state == "open") Button(stringResource(Res.string.rcards_pr_ask_merge, botName), onClick = { asking = PrAsk.Merge }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, leadingIcon = Lucide.GitMerge)
            Button(stringResource(Res.string.rcards_pr_mark_closed), onClick = onClosed, size = ButtonSize.Small, variant = ButtonVariant.Ghost, leadingIcon = Lucide.X)
        }
        if (found.others.isNotEmpty()) {
            Text(stringResource(Res.string.rcards_pr_others), style = Theme[typography][caption], color = Theme[colors][textTertiary])
            found.others.take(5).forEach { other ->
                Text("#${other.number} ${other.title}", style = Theme[typography][caption], color = Theme[colors][accentText], maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.handCursor().clickable(role = Role.Button) { runCatching { uris.openUri(other.url) } }.padding(vertical = 2.dp))
            }
        }
    }
    asking?.let { ask ->
        val message = when (ask) {
            PrAsk.Fix -> stringResource(Res.string.rcards_pr_fix_message, pr.number, pr.checks?.failing?.joinToString(", ").orEmpty().ifEmpty { "—" })
            PrAsk.Merge -> stringResource(Res.string.rcards_pr_merge_message, pr.number)
        }
        Dialog(
            visible = true,
            onDismissRequest = { asking = null },
            title = stringResource(if (ask == PrAsk.Fix) Res.string.rcards_pr_ask_fix else Res.string.rcards_pr_ask_merge, botName),
            message = stringResource(if (ask == PrAsk.Merge) Res.string.rcards_pr_merge_warning else Res.string.rcards_pr_paid_turn),
            actions = {
                Button(stringResource(Res.string.rcards_cancel), onClick = { asking = null }, variant = ButtonVariant.Ghost)
                Button(stringResource(Res.string.rcards_pr_to_composer), onClick = { asking = null; host.compose(message) }, variant = ButtonVariant.Ghost)
                val send = host.send
                if (send != null) Button(stringResource(Res.string.rcards_pr_send), onClick = { asking = null; send(message) }, variant = if (ask == PrAsk.Merge) ButtonVariant.Danger else ButtonVariant.Primary)
            },
        ) {
            Text(message, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
        }
    }
}
