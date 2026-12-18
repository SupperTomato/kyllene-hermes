package dev.hermeskotlin.ui.voice

import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.stringResource
import dev.hermeskotlin.ui.resources.*
import com.composables.icons.lucide.Mic
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*

/**
 * The voice screen's note (voice4): Whisper heard only noise, so nothing was sent, or the earphones' microphone sent
 * only silence and the phone's took over. It shows over the controls until the next words are heard; the chat's banner
 * says the same when the voice chat is folded. Nothing while there's none.
 */
@Composable
internal fun Voice4VoiceNote(note: String?, modifier: Modifier = Modifier, compact: Boolean = false) {
    if (note.isNullOrBlank()) return
    val tint = Theme[colors][textSecondary]
    val ink = Theme[colors][text]
    val micSwitch = note == stringResource(Res.string.port4_voice4_phone_mic) || note == VOICE4_PHONE_MIC_FALLBACK
    Row(
        modifier
            .widthIn(max = 320.dp)
            // On the cover screen it keeps clear of the captions above and takes one line, so they keep theirs.
            .padding(top = 8.dp, bottom = if (compact) 0.dp else 8.dp)
            .padding(horizontal = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnstyledIcon(if (micSwitch) Lucide.Mic else Lucide.AudioLines, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(14.dp))
        Text(
            note,
            style = Theme[typography][bodySmall].copy(fontWeight = FontWeight.Medium),
            color = ink,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
