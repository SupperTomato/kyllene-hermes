package dev.hermeskotlin.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.accent
import dev.hermeskotlin.designsystem.accentSoft
import dev.hermeskotlin.designsystem.accentStroke
import dev.hermeskotlin.designsystem.accentText
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.label
import dev.hermeskotlin.designsystem.onAccent
import dev.hermeskotlin.designsystem.rememberHoverIndication
import dev.hermeskotlin.designsystem.surface2
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.typography

/**
 * A suggested next step under a reply ("Add to calendar"): a 34dp pill outlined in the accent's hairline with the
 * accent's text colour, in a full-height touch target.
 */
@Composable
fun SuggestionChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val interaction = remember { MutableInteractionSource() }
    val ink = Theme[colors][accentText]
    Box(
        modifier
            .heightIn(min = MinTouchTarget)
            .handCursor()
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = 34.dp)
                .clip(CircleShape)
                .border(1.dp, Theme[colors][accentStroke], CircleShape)
                .indication(interaction, rememberHoverIndication(ink, CircleShape))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) UnstyledIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
            Text(text, style = Theme[typography][label].copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium), color = ink, singleLine = true)
        }
    }
}

/**
 * A small 24dp marker ("Gateway", "Paid", "Android") on the raised glass in the secondary text colour; [gold] for what
 * needs the user ("Needs you"), on the accent's tint in its text colour. Not clickable.
 */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier, gold: Boolean = false, icon: ImageVector? = null) {
    val ink = if (gold) Theme[colors][accentText] else Theme[colors][textSecondary]
    Row(
        modifier
            .heightIn(min = 24.dp)
            .background(if (gold) Theme[colors][accentSoft] else Theme[colors][surface2], CircleShape)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) UnstyledIcon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(12.dp))
        Text(text, style = Theme[typography][label].copy(fontSize = 12.sp, lineHeight = 14.sp), color = ink, singleLine = true)
    }
}

/** A count on the accent's fill (unread chats, waiting approvals): 20dp tall, at least round. */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .background(Theme[colors][accent], CircleShape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            style = Theme[typography][label].copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold),
            color = Theme[colors][onAccent],
            singleLine = true,
        )
    }
}
