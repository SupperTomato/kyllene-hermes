package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import dev.hermeskotlin.designsystem.components.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldAlert
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*

/*
 * Round 4 polish6: pieces the safety pages (Screen control, Anti-theft) share. Their rows' words start 14dp inside the
 * card; group labels sit on that edge in the secondary text, and a riskier switch carries a mark in the danger colour.
 */

/** Where every line of text on these pages starts. */
internal val PolishEdge = 14.dp

/** A group label over its card, on the rows' own left edge and in the secondary text, so it reads at a glance. */
@Composable
internal fun PolishGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
            color = Theme[colors][textSecondary],
            modifier = Modifier.padding(start = PolishEdge).semantics { heading() },
        )
        LunaGroup(null, content = content)
    }
}

/** A small mark that a switch reaches further than the others: a shield and a few words, in the danger colour. */
@Composable
internal fun PolishRiskMark(words: String) {
    val shape = RoundedCornerShape(Theme[radii][radiusSmall])
    Row(
        Modifier.background(Theme[colors][dangerSoft], shape).border(1.dp, Theme[colors][danger].fade(0.6f), shape).padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UnstyledIcon(Lucide.ShieldAlert, contentDescription = null, tint = Theme[colors][danger], modifier = Modifier.size(14.dp))
        Text(words, style = Theme[typography][label].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][danger], maxLines = 1)
    }
}

/** An icon and a line beside it, in [color]. */
@Composable
internal fun PolishLine(icon: ImageVector, said: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        UnstyledIcon(icon, contentDescription = null, tint = color, modifier = Modifier.padding(top = 2.dp).size(14.dp))
        Text(said, style = Theme[typography][bodySmall], color = color, modifier = Modifier.weight(1f))
    }
}

/**
 * A switch with its title, a [risk] mark under it when it reaches further, and what it does in full (never folded
 * away: these words are the safeguards). The switch sits level with the title; the whole row toggles it.
 */
@Composable
internal fun PolishSwitch(title: String, detail: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, risk: String? = null, enabled: Boolean = true) {
    if (!settingRowShown(title, detail)) return
    Column(
        Modifier
            .fillMaxWidth()
            .lunaSettingTarget(title)
            .handCursor(enabled)
            .alpha(if (enabled) 1f else 0.5f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = PolishEdge, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = Theme[typography][body].copy(fontWeight = FontWeight.SemiBold), color = Theme[colors][text], modifier = Modifier.weight(1f))
            Switch(checked)
        }
        if (risk != null) PolishRiskMark(risk)
        Text(detail, style = Theme[typography][bodySmall].copy(fontSize = 13.5.sp), color = Theme[colors][text])
    }
}
