package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.models.ModelOption
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * The model picker's rows for a model id its catalog doesn't list: "Use <id>" for the [candidate] typed into the
 * search, which is kept as a custom model once used, or, while the picker has no search box ([canType]), a row that
 * opens one for typing an id.
 */
internal fun LazyListScope.modelCustomRows(
    candidate: ModelOption?,
    canType: Boolean,
    providerNames: Map<String, String>,
    onType: () -> Unit,
    onUse: (ModelOption) -> Unit,
) {
    when {
        candidate != null -> item(key = "custom-model") {
            val provider = providerNames[candidate.provider] ?: candidate.provider
            ModelCustomRow(
                Lucide.Plus,
                stringResource(Res.string.models_usage_custom_use, candidate.id),
                stringResource(Res.string.models_usage_custom_note, provider),
            ) { onUse(candidate) }
        }
        canType -> item(key = "custom-model-type") {
            ModelCustomRow(Lucide.Keyboard, stringResource(Res.string.models_usage_custom_type), null, onType)
        }
    }
}

@Composable
private fun ModelCustomRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, note: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .lunaSegment(first = true, last = true)
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = LunaSheetRowEdge, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dev.hermeskotlin.designsystem.components.TintedIcon(
            icon, Theme[colors][dev.hermeskotlin.designsystem.tintSilver], size = dev.hermeskotlin.designsystem.components.TintedIconSize.Small,
        )
        Text(label, style = Theme[typography][dev.hermeskotlin.designsystem.body], color = Theme[colors][text], maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        note?.let { Text(it, style = Theme[typography][caption], color = Theme[colors][textTertiary], maxLines = 1) }
    }
}
