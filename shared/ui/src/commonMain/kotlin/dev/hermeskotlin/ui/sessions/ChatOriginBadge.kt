package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.fade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Server
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Where another gateway's chat lives, as its row's badge says it: the gateway's name, then its profile unless that is
 * the default one ("Box · ops", "Mac"). This gateway's own rows carry none.
 */
internal fun chatOriginBadge(gatewayLabel: String, profile: String?): String =
    if (profile.isNullOrBlank() || profile == "default") gatewayLabel else "$gatewayLabel \u00B7 $profile"

/**
 * A small pill naming another gateway (and profile) on a chat row: the gateway icon the app uses elsewhere, in the
 * design system's tag look (a grey pill with a hairline, in the text's ink), so it reads apart from the preview beside it.
 * Capped in width, so a long name can't take the row.
 */
@Composable
internal fun ChatOriginBadge(origin: String, modifier: Modifier = Modifier) {
    // Darker than the preview's ink on a grey pill, so it never reads as part of the preview.
    val ink = Theme[colors][text]
    val said = stringResource(Res.string.port4_chatnav4_origin_badge, origin)
    Row(
        modifier
            .widthIn(max = 120.dp)
            .heightIn(min = 18.dp)
            .background(Theme[colors][surface3], CircleShape)
            .border(1.dp, Theme[colors][textSecondary].fade(0.8f), CircleShape)
            .padding(start = 6.dp, end = 7.dp)
            .clearAndSetSemantics { contentDescription = said },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.Server, contentDescription = null, tint = ink, modifier = Modifier.size(11.dp))
        Text(
            origin,
            style = Theme[typography][label].copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
