package dev.hermeskotlin.ui.agents4

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.BadgeCheck
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.FileDiff
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.agents4.SessionChanges
import dev.hermeskotlin.core.agents4.SessionVerification
import dev.hermeskotlin.core.agents4.sessionChanges
import dev.hermeskotlin.core.agents4.sessionVerification
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.CopyableOnDesktop
import dev.hermeskotlin.ui.chat.DiffText
import dev.hermeskotlin.ui.chat.Well
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The chat's whole-session card at the top of its checkpoints: everything the agent changed in the working folder this
 * session (`rollback.session_diff`), and, where the gateway answers `verification.status`, the best known check of that
 * work. Read only while the card is open, and again each time it's opened. After hermes-mobile-android's ChangesSheet
 * (MIT).
 */
@Composable
internal fun SessionChangesCard(chat: ChatSession?) {
    chat ?: return
    var expanded by remember(chat) { mutableStateOf(false) }
    var changes by remember(chat) { mutableStateOf<SessionChanges?>(null) }
    var verification by remember(chat) { mutableStateOf<SessionVerification?>(null) }
    LaunchedEffect(chat, expanded) {
        if (!expanded) return@LaunchedEffect
        changes = null
        verification = null
        changes = chat.sessionChanges()
        verification = chat.sessionVerification()
    }
    if (changes?.unsupported == true) return
    SessionChangesCardView(expanded, changes, verification, onToggle = { expanded = !expanded })
}

/** The card as drawn, apart from its reads, so snapshots can draw it from sample data. */
@Composable
internal fun SessionChangesCardView(
    expanded: Boolean,
    changes: SessionChanges?,
    verification: SessionVerification?,
    onToggle: () -> Unit,
) {
    val shape = RoundedCornerShape(Theme[radii][radiusLarge])
    Column(
        Modifier
            .fillMaxWidth()
            .glass(shape)
            .then(if (expanded) Modifier.border(1.dp, Theme[colors][accentStroke], shape) else Modifier),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .handCursor()
                .clickable(role = Role.Button, onClickLabel = stringResource(if (expanded) Res.string.ag4_session_hide else Res.string.ag4_session_show), onClick = onToggle)
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TintedIcon(Lucide.FileDiff, Theme[colors][if (expanded) accent else tintSky], size = TintedIconSize.Small)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringResource(Res.string.ag4_session_title),
                    style = Theme[typography][body].copy(fontWeight = FontWeight.Medium),
                    color = Theme[colors][text],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(Res.string.ag4_session_subtitle),
                    style = Theme[typography][caption],
                    color = Theme[colors][textTertiary],
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            UnstyledIcon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = Theme[colors][if (expanded) accentText else textTertiary],
                modifier = Modifier.size(16.dp),
            )
        }
        if (!expanded) return@Column
        verification?.takeIf { it.worthShowing }?.let { VerificationLine(it) }
        when {
            changes == null -> Well { Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { Spinner() } }
            !changes.enabled -> Well { Note(stringResource(Res.string.ag4_session_off)) }
            changes.diff.error != null -> Well {
                CopyableOnDesktop { Text(changes.diff.error.orEmpty(), style = Theme[typography][bodySmall], color = Theme[colors][danger], modifier = Modifier.padding(14.dp)) }
            }
            changes.empty -> Well { Note(stringResource(Res.string.ag4_session_empty)) }
            else -> Well {
                Column {
                    DiffText(changes.diff)
                    if (changes.cut) Note(stringResource(Res.string.ag4_session_cut, changes.diffLines))
                }
            }
        }
    }
}

@Composable
private fun Note(words: String) {
    Text(words, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary], modifier = Modifier.padding(14.dp))
}

/** "Checked: tests passed (pytest -q)", or that nothing checked the changes: the gateway's own evidence, as it says it. */
@Composable
private fun VerificationLine(v: SessionVerification) {
    val (icon, tint, words) = when {
        v.passed -> Triple(Lucide.BadgeCheck, Theme[colors][success], stringResource(Res.string.ag4_verify_passed))
        v.failed -> Triple(Lucide.CircleAlert, Theme[colors][danger], stringResource(Res.string.ag4_verify_failed))
        v.status == "unverified" -> Triple(Lucide.Info, Theme[colors][warning], stringResource(Res.string.ag4_verify_unverified))
        v.status == "stale" -> Triple(Lucide.Info, Theme[colors][warning], stringResource(Res.string.ag4_verify_stale))
        else -> Triple(Lucide.Info, Theme[colors][textTertiary], stringResource(Res.string.ag4_verify_other, v.status))
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        UnstyledIcon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(words, style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium), color = Theme[colors][text])
            v.command?.let {
                CopyableOnDesktop { Text(it, style = Theme[typography][code], color = Theme[colors][textSecondary], maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            v.summary?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
    }
}
