package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.access.PhoneActivity
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/*
 * Round 4, phonetools4 [R4-1-13]: the record of every phone-tool call on the Activity page (Settings › Phone tools ›
 * Agents' access › Activity). PhoneAccessSettings.kt calls these with one line each: who held a refused call back, and
 * what the agent asked, shortened.
 */

/** "you said no" or "blocked by a setting" for a refused call the record knows more of; null otherwise. */
@Composable
internal fun phoneTools4RefusedText(entry: PhoneActivity): String? = when (entry.refusedBy) {
    PhoneActivity.RefusedBy.User -> stringResource(Res.string.ptl4_rec_refused_user)
    PhoneActivity.RefusedBy.Setting -> stringResource(Res.string.ptl4_rec_refused_setting)
    null -> null
}

/** What the agent asked, under an entry, as plain text. Nothing for older entries, which didn't keep it. */
@Composable
internal fun PhoneTools4AskedLine(entry: PhoneActivity) {
    val asked = entry.asked?.takeIf { it.isNotBlank() } ?: return
    Text(
        stringResource(Res.string.ptl4_rec_asked, asked),
        style = Theme[typography][bodySmall],
        color = Theme[colors][textTertiary],
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Under the page's intro: what an entry says now, and how long it's kept. */
@Composable
internal fun PhoneTools4RecordNote() {
    Text(
        stringResource(Res.string.ptl4_rec_note),
        style = Theme[typography][bodySmall],
        color = Theme[colors][textTertiary],
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}
