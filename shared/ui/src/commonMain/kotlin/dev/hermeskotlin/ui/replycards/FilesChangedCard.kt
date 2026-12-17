package dev.hermeskotlin.ui.replycards

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FileDiff
import com.composables.icons.lucide.FileMinus
import com.composables.icons.lucide.FilePen
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MoveRight
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.replycards.TurnFileChanges
import dev.hermeskotlin.core.replycards.TurnFileChanges.Action
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.chat.LocalOpenToolDetails
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Under a finished reply whose turn wrote or patched files: "3 files changed +40 −12", folded; open, each file with
 * what happened to it and its counts, and a tap opens the call that changed it (its diff) in the tool details.
 */
@Composable
internal fun FilesChangedCard(message: ChatMessage.Assistant) {
    if (message.streaming || !LocalAppSettings.current.replyCards.filesChanged) return
    val summary = remember(message.tools) { runCatching { TurnFileChanges.summarize(message.tools) }.getOrNull() } ?: return
    var open by rememberSaveable(message.key) { mutableStateOf(false) }
    val openDetails = LocalOpenToolDetails.current
    val shape = RoundedCornerShape(Theme[radii][radiusMedium])
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, Theme[colors][stroke], shape).animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).handCursor().clickable(role = Role.Button) { open = !open }.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UnstyledIcon(Lucide.FileDiff, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp))
            Text(
                pluralStringResource(Res.plurals.rcards_files_changed, summary.files.size, summary.files.size),
                style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
                color = Theme[colors][text],
                modifier = Modifier.weight(1f),
            )
            Counts(summary.added, summary.removed)
            UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(14.dp).rotate(if (open) 90f else 0f))
        }
        if (open) {
            summary.files.forEach { file ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 36.dp)
                        .then(if (openDetails != null) Modifier.handCursor().clickable(role = Role.Button) { openDetails(message.key, file.toolId) } else Modifier)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val (icon, tint, word) = when (file.action) {
                        Action.Added -> Triple(Lucide.FilePlus, Theme[colors][success], stringResource(Res.string.rcards_file_added))
                        Action.Deleted -> Triple(Lucide.FileMinus, Theme[colors][danger], stringResource(Res.string.rcards_file_deleted))
                        Action.Renamed -> Triple(Lucide.MoveRight, Theme[colors][accentText], stringResource(Res.string.rcards_file_renamed))
                        Action.Modified -> Triple(Lucide.FilePen, Theme[colors][warning], stringResource(Res.string.rcards_file_modified))
                    }
                    UnstyledIcon(icon, contentDescription = word, tint = tint, modifier = Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(file.path.substringAfterLast('/'), style = Theme[typography][code], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val folder = file.path.substringBeforeLast('/', "")
                        val line = listOfNotNull(file.from?.let { stringResource(Res.string.rcards_file_from, it) }, folder.takeIf { it.isNotEmpty() }).joinToString(" · ")
                        if (line.isNotEmpty()) Text(line, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Counts(file.added, file.removed)
                }
            }
        }
    }
}

@Composable
private fun Counts(added: Int, removed: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("+$added", style = Theme[typography][code], color = Theme[colors][success])
        Text("−$removed", style = Theme[typography][code], color = Theme[colors][danger])
    }
}
