package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sparkles
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ReviewChange
import dev.hermeskotlin.core.chat.ReviewFiles
import dev.hermeskotlin.core.chat.ReviewSummary
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Hermes's self-improvement review as a quiet row: what it updated (memory, the user profile, a skill), opening to each
 * change with Open, which shows the changed file in the file viewer. Null when [text] isn't a review, so the caller
 * draws its plain notice.
 */
@Composable
internal fun ReviewSummaryRow(text: String): Unit? {
    val review = remember(text) { ReviewSummary.parse(text) } ?: return null
    var open by rememberSaveable(text) { mutableStateOf(false) }
    val title = reviewTitle(review)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(Theme[radii][radiusSmall])).handCursor()
                .clickable(role = Role.Button) { open = !open }.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            UnstyledIcon(Lucide.Sparkles, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            Text(title, style = Theme[typography][caption], color = Theme[colors][textSecondary])
            UnstyledIcon(
                if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = Theme[colors][textMuted],
                modifier = Modifier.size(12.dp),
            )
        }
        if (open) review.changes.forEach { change -> ReviewChangeLine(change) }
    }
    return Unit
}

@Composable
private fun reviewTitle(review: ReviewSummary): String {
    val kinds = review.kinds - ReviewChange.Kind.Other
    return stringResource(
        when {
            kinds.size > 1 -> Res.string.port2_review_memory_and_skills
            ReviewChange.Kind.Skill in kinds -> Res.string.port2_review_skill
            ReviewChange.Kind.UserProfile in kinds -> Res.string.port2_review_user_profile
            ReviewChange.Kind.Memory in kinds -> Res.string.port2_review_memory
            else -> Res.string.port2_review_saved
        },
    )
}

/** One change, as Hermes wrote it, and Open where its file can be found. */
@Composable
private fun ReviewChangeLine(change: ReviewChange) {
    val openFile = LocalFileLinks.current
    // The chat's gateway and profile, as the file viewer reads files for it.
    val scope = (LocalWidgetFiles.current?.identity as? Pair<*, *>)
    val gateway = scope?.first as? GatewayUrl
    val profile = scope?.second as? String
    val coroutines = rememberCoroutineScope()
    val memory = ReviewFiles.memoryPath(change.kind, profile)
    val skill = change.skill.takeIf { change.kind == ReviewChange.Kind.Skill && gateway != null }
    val onOpen: (() -> Unit)? = when {
        openFile == null -> null
        memory != null -> ({ openFile(memory) })
        skill != null && gateway != null -> ({
            coroutines.launch {
                val files = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<ReviewFiles>() }.getOrNull() ?: return@launch
                files.skillPath(gateway, profile, skill)?.let(openFile)
            }
        })
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            change.text,
            Modifier.weight(1f, fill = false),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (onOpen != null) {
            Text(
                stringResource(Res.string.port2_review_open),
                Modifier.clip(RoundedCornerShape(Theme[radii][radiusSmall])).handCursor()
                    .clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 6.dp, vertical = 4.dp),
                style = Theme[typography][caption],
                color = Theme[colors][accentText],
            )
        }
    }
}
