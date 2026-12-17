package dev.hermeskotlin.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Volume1
import com.composables.icons.lucide.X
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.voice.VoiceMood
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The warning that a spoken line started with the volume all but off ([SpokenVolumeWarning]): one line, with Turn up,
 * which raises it, and a close. Nothing while there's no warning.
 */
@Composable
internal fun SpokenVolumeNotice(modifier: Modifier = Modifier) {
    val shown by SpokenVolumeWarning.shown.collectAsState()
    if (shown == null) return
    val tint = Theme[colors][warning]
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(tint.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        UnstyledIcon(Lucide.Volume1, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(
            stringResource(Res.string.port2_vo_low_volume),
            style = Theme[typography][bodySmall],
            color = Theme[colors][text],
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(Res.string.port2_vo_low_volume_raise),
            style = Theme[typography][bodySmall],
            fontWeight = FontWeight.SemiBold,
            color = Theme[colors][accentText],
            modifier = Modifier
                .clickable(role = Role.Button) { SpokenVolumeWarning.raise() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
        UnstyledIcon(
            Lucide.X,
            contentDescription = null,
            tint = Theme[colors][textTertiary],
            modifier = Modifier
                .size(28.dp)
                .clickable(role = Role.Button) { SpokenVolumeWarning.dismiss() }
                .padding(6.dp),
        )
    }
}

/** The colour [mood] gives the voice's orb; null keeps the accent. */
internal fun moodTint(mood: VoiceMood?): Color? = when (mood) {
    VoiceMood.Happy -> Color(0xFFF2A33A)
    VoiceMood.Sad -> Color(0xFF5B8DEF)
    VoiceMood.Surprised -> Color(0xFFA66CFF)
    VoiceMood.Angry -> Color(0xFFE5484D)
    VoiceMood.Embarrassed -> Color(0xFFEC6FA9)
    VoiceMood.Neutral, null -> null
}
