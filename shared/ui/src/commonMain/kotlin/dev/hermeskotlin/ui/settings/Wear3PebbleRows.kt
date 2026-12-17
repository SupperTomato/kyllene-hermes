package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Volume2
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SpeechInputSource
import dev.hermeskotlin.core.settings.Wear3PebbleSpeech
import dev.hermeskotlin.core.settings.Wear3Settings
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.designsystem.text as textColor
import dev.hermeskotlin.designsystem.text
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Connected devices › Pebble, round 3 (wear3): the reply's voice on the watch's speaker (off), how a
 * question is written down (Pebble's dictation, then the phone when that can't be had), and voice memos into the notes
 * inbox. All need a Pebble with a speaker or a microphone and the newer watchapp; the watch says what it can do.
 */
@Composable
internal fun Wear3PebbleRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val s = settings.wear3
    fun set(change: (Wear3Settings) -> Wear3Settings) = onUpdate { it.copy(wear3 = change(it.wear3)) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wear3_pebble_speaker),
        detail = stringResource(Res.string.wear3_pebble_speaker_detail),
        checked = s.pebbleSpeaker,
        onCheckedChange = { on -> set { it.copy(pebbleSpeaker = on) } },
        icon = Lucide.Volume2,
    )
    Divider()
    val title = stringResource(Res.string.wear3_pebble_speech)
    val detail = stringResource(
        if (settings.speechInputSource == SpeechInputSource.Hermes) Res.string.wear3_pebble_speech_detail_gateway else Res.string.wear3_pebble_speech_detail,
    )
    if (settingShown(title, detail)) {
        val auto = stringResource(Res.string.wear3_pebble_speech_auto)
        val pebble = stringResource(Res.string.wear3_pebble_speech_pebble)
        val phone = stringResource(Res.string.wear3_pebble_speech_phone)
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Theme[typography][body], color = Theme[colors][text])
                Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            SegmentedControl(
                options = Wear3PebbleSpeech.entries,
                selected = s.pebbleSpeech,
                onSelect = { value -> set { it.copy(pebbleSpeech = value) } },
                optionLabel = { v ->
                    when (v) {
                        Wear3PebbleSpeech.Auto -> auto
                        Wear3PebbleSpeech.PebbleDictation -> pebble
                        Wear3PebbleSpeech.Phone -> phone
                    }
                },
            )
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.wear3_pebble_memos),
        detail = stringResource(
            if (settings.speechInputSource == SpeechInputSource.Hermes) Res.string.wear3_pebble_memos_detail_gateway else Res.string.wear3_pebble_memos_detail,
        ),
        checked = s.pebbleMemos,
        onCheckedChange = { on -> set { it.copy(pebbleMemos = on) } },
        icon = Lucide.Mic,
    )
}
