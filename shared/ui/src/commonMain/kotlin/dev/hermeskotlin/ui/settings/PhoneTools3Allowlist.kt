package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Trash2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.phone.tools3.PhoneIntentRules
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Under the Intents tool: the actions and apps it may send to, one per row with Remove, and a field to add one
 * (an intent action such as `net.dinglisch.android.tasker.ACTION_TASK`, or a package such as `com.arlosoft.macrodroid`).
 */
@Composable
internal fun PhoneTools3Allowlist(entries: List<String>, onChange: (List<String>) -> Unit) {
    Column(Modifier.padding(start = 60.dp, end = 6.dp, top = 6.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            stringResource(if (entries.isEmpty()) Res.string.pt3_intent_allow_empty else Res.string.pt3_intent_allow_intro),
            style = Theme[typography][bodySmall],
            color = Theme[colors][textTertiary],
        )
        for (entry in entries) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry, style = Theme[typography][bodySmall], color = Theme[colors][text], modifier = Modifier.weight(1f))
                IconButton(Lucide.Trash2, contentDescription = stringResource(Res.string.pt3_intent_allow_remove, entry), onClick = { onChange(entries - entry) })
            }
        }
        val field = remember { TextFieldState() }
        var wrong by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                field,
                modifier = Modifier.weight(1f),
                placeholder = stringResource(Res.string.pt3_intent_allow_hint),
                error = if (wrong) stringResource(Res.string.pt3_intent_allow_wrong) else null,
            )
            IconButton(Lucide.Plus, contentDescription = stringResource(Res.string.pt3_intent_allow_add), onClick = {
                val entry = PhoneIntentRules.entry(field.text.toString())
                wrong = entry == null
                if (entry != null) {
                    if (entry !in entries) onChange(entries + entry)
                    field.clearText()
                }
            })
        }
    }
}
