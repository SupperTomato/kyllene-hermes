package dev.hermeskotlin.ui.apiserver

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.body
import dev.hermeskotlin.designsystem.bodySmall
import dev.hermeskotlin.designsystem.code
import dev.hermeskotlin.designsystem.colors
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.TintedIcon
import dev.hermeskotlin.designsystem.components.handCursor
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.textSecondary
import dev.hermeskotlin.designsystem.textTertiary
import dev.hermeskotlin.designsystem.typography
import dev.hermeskotlin.ui.resources.*

/* polish9: the rows of the Chats and About tabs, their lines in the secondary text colour. Looks only. */

/**
 * A row of the page's cards: a tinted icon, the title and up to two lines under it in the secondary text colour (the
 * onboarding rows' tertiary is too faint for what these say), and a chevron when it opens something.
 */
@Composable
internal fun ApiServerRow(
    icon: ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    titleText: String,
    detail: String? = null,
    detailMono: Boolean = false,
    /** When, quietly at the end of the line under the title (Chats). */
    meta: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null) Modifier.handCursor().clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titleText, style = Theme[typography][body], color = Theme[colors][textColor], maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank() || !meta.isNullOrBlank()) {
                // The line under the title, with when at its end, so a long title keeps the row's full width.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        detail.orEmpty(),
                        style = Theme[typography][if (detailMono) code else bodySmall],
                        color = Theme[colors][textSecondary],
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!meta.isNullOrBlank()) Text(meta, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary], maxLines = 1)
                }
            }
        }

        if (onClick != null) UnstyledIcon(Lucide.ChevronRight, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(18.dp))
    }
}
