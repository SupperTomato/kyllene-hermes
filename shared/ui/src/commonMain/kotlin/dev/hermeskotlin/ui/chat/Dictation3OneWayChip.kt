package dev.hermeskotlin.ui.chat

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.LocalAppSettings
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.stringResource

/**
 * Over a spoken draft (as dictation left it, or with a voice memo) with Settings › Voice › One-way voice notes on: the
 * chip that says it goes one-way, and turns that off (or on again) for this message.
 */
@Composable
internal fun Dictation3OneWayChip(actions: ChatActions) {
    val d3 = actions.dictation3 ?: return
    val oneWay = d3.oneWay ?: return
    if (!LocalAppSettings.current.dictation3.oneWay) return
    val choice by oneWay.choice.collectAsState()
    // Read so a memo added or taken out, or the text edited, redraws it.
    val staged by (d3.memoTray?.staged ?: MutableStateFlow(emptyList())).collectAsState()
    val typed = actions.composer.text.toString()
    if (staged.isEmpty() && !d3.spokenDraft(typed)) return
    val on = choice ?: true
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Chip(stringResource(Res.string.dict3_oneway_chip), selected = on, onClick = oneWay::toggle)
        Text(
            stringResource(if (on) Res.string.dict3_oneway_on else Res.string.dict3_oneway_off),
            Modifier.padding(start = 8.dp),
            style = Theme[typography][caption],
            color = Theme[colors][textTertiary],
        )
    }
}
