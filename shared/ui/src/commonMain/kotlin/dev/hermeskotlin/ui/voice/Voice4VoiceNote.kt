package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
internal fun Voice4VoiceNote(note: String?, modifier: Modifier = Modifier) {
    if (note.isNullOrBlank()) return
    val tint = Theme[colors][accent]
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .background(tint.fade(0.14f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.AudioLines, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(note, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
    }
}
