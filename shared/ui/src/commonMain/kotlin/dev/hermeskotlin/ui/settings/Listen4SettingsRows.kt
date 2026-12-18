package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Listen4Settings
import dev.hermeskotlin.core.settings.Listen4WakeEngineChoice
import dev.hermeskotlin.core.voice.handsfree.HandsFreeModelPack
import dev.hermeskotlin.core.voice.handsfree.HandsFreePackState
import dev.hermeskotlin.core.voice.listen4.Listen4Models
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.chat.formatBytes
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.wearlink.Listen4KeywordSensitivity
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/*
 * Settings rows for listen4 (phone only, all off by default): what listens for the wake phrase and the keyword
 * model's pack (Voice › Wake phrase), and "send now" and "hold on" in a voice chat (Voice › Wake phrase › Hands-free).
 * Other apps' audio is in Listen4PlaybackRows.kt.
 */

/** listen4's keyword pack, when this build has one; null in a screenshot test, on the desktop, or in `foss`. */
@Composable
internal fun rememberListen4KeywordPack(): HandsFreeModelPack? = remember {
    runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Listen4Models>()?.keywords }.getOrNull()
}

internal fun listen4Update(onUpdate: ((AppSettings) -> AppSettings) -> Unit, change: (Listen4Settings) -> Listen4Settings) =
    onUpdate { it.copy(listen4 = change(it.listen4)) }

/**
 * Under the wake phrase, while it's on: Listen with (the recognizer or the keyword model), the model's pack and how
 * readily it wakes. Each row ends with its own divider, as the wake phrase's rows do.
 */
@Composable
internal fun Listen4WakeRows(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    pack: HandsFreeModelPack? = rememberListen4KeywordPack(),
    phone: Boolean = !isDesktop,
) {
    if (!phone || !settings.wakePhrase || pack == null) return
    val prefs = settings.listen4
    val state by pack.state.collectAsState()
    var asking by remember { mutableStateOf(false) }
    val engineLabels = mapOf(
        Listen4WakeEngineChoice.Recognizer to stringResource(Res.string.listen4_engine_recognizer),
        Listen4WakeEngineChoice.KeywordModel to stringResource(Res.string.listen4_engine_keyword),
    )
    val modelName = stringResource(Res.string.listen4_model_title)
    Field(
        stringResource(Res.string.listen4_engine_title),
        detail = stringResource(
            if (prefs.wakeEngine == Listen4WakeEngineChoice.KeywordModel) Res.string.listen4_engine_keyword_detail
            else Res.string.listen4_engine_recognizer_detail,
        ),
    ) {
        SegmentedControl(
            options = Listen4WakeEngineChoice.entries,
            selected = prefs.wakeEngine,
            onSelect = { picked ->
                // The model comes down only once its download is agreed to, with its size shown.
                if (picked == Listen4WakeEngineChoice.KeywordModel && state != HandsFreePackState.Installed) asking = true
                else listen4Update(onUpdate) { it.copy(wakeEngine = picked) }
            },
            optionLabel = { engineLabels.getValue(it) },
        )
    }
    Divider()
    if (prefs.wakeEngine == Listen4WakeEngineChoice.KeywordModel || state != HandsFreePackState.NotInstalled) {
        WakeListening3PackRow(
            pack = pack,
            title = modelName,
            about = stringResource(Res.string.listen4_model_detail, formatBytes(pack.spec.totalBytes)),
            // Without the model, the recognizer listens again and the commands have nothing to hear them.
            onDeleted = { listen4Update(onUpdate) { it.copy(wakeEngine = Listen4WakeEngineChoice.Recognizer, callCommands = false) } },
        )
        Divider()
    }
    if (prefs.wakeEngine == Listen4WakeEngineChoice.KeywordModel) {
        val sensitivityLabels = mapOf(
            Listen4KeywordSensitivity.Relaxed to stringResource(Res.string.listen4_sensitivity_relaxed),
            Listen4KeywordSensitivity.Normal to stringResource(Res.string.listen4_sensitivity_normal),
            Listen4KeywordSensitivity.Strict to stringResource(Res.string.listen4_sensitivity_strict),
        )
        Field(stringResource(Res.string.listen4_sensitivity_title), detail = stringResource(Res.string.listen4_sensitivity_detail)) {
            SegmentedControl(
                options = Listen4KeywordSensitivity.entries,
                selected = prefs.keywordSensitivity,
                onSelect = { picked -> listen4Update(onUpdate) { it.copy(keywordSensitivity = picked) } },
                optionLabel = { sensitivityLabels.getValue(it) },
            )
        }
        Divider()
    }
    WakeListening3DownloadDialog(pack, if (asking) modelName else null, onDismiss = { asking = false }) {
        pack.download()
        listen4Update(onUpdate) { it.copy(wakeEngine = Listen4WakeEngineChoice.KeywordModel) }
        asking = false
    }
}

/** "Send now" and "hold on" while you talk in a voice chat (off by default). Starts with its own divider. */
@Composable
internal fun Listen4CommandRow(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    pack: HandsFreeModelPack? = rememberListen4KeywordPack(),
    phone: Boolean = !isDesktop,
) {
    if (!phone || pack == null) return
    val state by pack.state.collectAsState()
    var asking by remember { mutableStateOf(false) }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.listen4_commands_title),
        detail = stringResource(Res.string.listen4_commands_detail),
        checked = settings.listen4.callCommands,
        onCheckedChange = { on ->
            if (on && state != HandsFreePackState.Installed) asking = true
            else listen4Update(onUpdate) { it.copy(callCommands = on) }
        },
    )
    if (settings.listen4.callCommands && state != HandsFreePackState.Installed) {
        Text(
            stringResource(Res.string.listen4_commands_needs_model),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            style = Theme[typography][bodySmall],
            color = Theme[colors][warning],
        )
    }
    WakeListening3DownloadDialog(pack, if (asking) stringResource(Res.string.listen4_model_title) else null, onDismiss = { asking = false }) {
        pack.download()
        listen4Update(onUpdate) { it.copy(callCommands = true) }
        asking = false
    }
}
