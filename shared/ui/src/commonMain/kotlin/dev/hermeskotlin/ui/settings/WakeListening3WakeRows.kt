package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.composeunstyled.theme.Theme
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.WAKE_RESUME_PHRASES_DEFAULT
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.core.voice.dictationLanguageFor
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.WakeListening3Phrases
import dev.hermeskotlin.ui.voice.WakePhraseMic
import dev.hermeskotlin.ui.voice.WakePhrases
import dev.hermeskotlin.ui.voice.WakeTaught
import dev.hermeskotlin.ui.voice.rememberMicrophonePermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The wake phrase's round-3 rows (phone only), under Settings › Voice › Wake phrase while it's on: teaching it how the
 * phrase is said. Each row ends with its own divider, as the wake phrase's rows do.
 */
@Composable
internal fun WakeListening3WakeRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    WakeListening3TeachRow(settings, onUpdate)
    WakeListening3ResumeRows(settings, onUpdate)
    SwitchRow(
        title = stringResource(Res.string.wl3_charging_title),
        detail = stringResource(Res.string.wl3_charging_detail),
        checked = settings.wakeListening3.wakeWhileCharging,
        onCheckedChange = { on -> wakeListening3Update(onUpdate) { it.copy(wakeWhileCharging = on) } },
    )
    Divider()
}

/** The resume phrase: on or off (off by default), and its phrases. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun WakeListening3ResumeRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val prefs = settings.wakeListening3
    SwitchRow(
        title = stringResource(Res.string.wl3_resume_title),
        detail = stringResource(Res.string.wl3_resume_detail),
        checked = prefs.wakeResume,
        onCheckedChange = { on ->
            // Off forgets the bookmarks too: nothing is kept for a phrase that isn't listened for.
            wakeListening3Update(onUpdate) { it.copy(wakeResume = on, resumeBookmarks = if (on) it.resumeBookmarks else emptyMap()) }
        },
    )
    Divider()
    if (!prefs.wakeResume) return
    val phrases = rememberTextFieldState(prefs.wakeResumePhrases)
    val saved by rememberUpdatedState(prefs.wakeResumePhrases)
    LaunchedEffect(phrases) {
        snapshotFlow { phrases.text.toString() }.distinctUntilChanged().debounce(RESUME_SETTLE_MS).collect { typed ->
            if (typed != saved) wakeListening3Update(onUpdate) { it.copy(wakeResumePhrases = typed) }
        }
    }
    Field(stringResource(Res.string.wl3_resume_phrases), detail = stringResource(Res.string.wl3_resume_phrases_detail)) {
        TextField(phrases, Modifier.fillMaxWidth(), placeholder = WAKE_RESUME_PHRASES_DEFAULT)
    }
    Divider()
}

private const val RESUME_SETTLE_MS = 300L

@Composable
private fun WakeListening3TeachRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val dictation = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<DeviceDictation>() }.getOrNull()?.takeIf { it.available() } }
    val learned = settings.wakeListening3.wakeLearned
    var teaching by remember { mutableStateOf(false) }
    val teachTitle = stringResource(Res.string.wl3_teach_title)
    val detail = stringResource(Res.string.wl3_teach_detail)
    val heardAs = if (learned.isEmpty()) stringResource(Res.string.wl3_teach_none) else stringResource(Res.string.wl3_teach_learned, learned.joinToString(", "))
    if (settingShown(teachTitle, detail)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(teachTitle, style = Theme[typography][body], color = Theme[colors][text])
            Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            Text(heardAs, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary])
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(stringResource(Res.string.wl3_teach_start), onClick = { teaching = true }, size = ButtonSize.Small, variant = ButtonVariant.Secondary, enabled = dictation != null)
                if (learned.isNotEmpty()) {
                    Button(stringResource(Res.string.wl3_teach_forget), onClick = {
                        wakeListening3Update(onUpdate) { it.copy(wakeLearned = emptyList()) }
                    }, size = ButtonSize.Small, variant = ButtonVariant.Ghost)
                }
            }
        }
        Divider()
    }
    if (teaching && dictation != null) WakeListening3TeachSheet(settings, dictation, onUpdate) { teaching = false }
}

/**
 * Asks for the wake phrase [WakeListening3Phrases.TEACH_TIMES] times and keeps how the phone's recognizer wrote each
 * one down that the phrase didn't already match. The audio goes to the recognizer for that one listen; nothing of it is
 * kept or sent anywhere else.
 */
@Composable
private fun WakeListening3TeachSheet(settings: AppSettings, dictation: DeviceDictation, onUpdate: ((AppSettings) -> AppSettings) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val microphone = rememberMicrophonePermission()
    val phrase = WakePhrases.parse(settings.wakePhrases).firstOrNull() ?: WakePhrases.DEFAULT
    val results = remember { mutableStateListOf<String>() }
    var listening by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val nothing = stringResource(Res.string.wl3_teach_nothing)
    val micNeeded = stringResource(Res.string.wl3_vm_mic_needed)
    val already = stringResource(Res.string.wl3_teach_already)
    val added = stringResource(Res.string.wl3_teach_added)
    val language = dictationLanguageFor(settings.dictationLanguage)?.tag
    fun listenOnce() {
        problem = null
        listening = true
        // The wake listen lets go of the microphone for this one.
        WakePhraseMic.claim()
        scope.launch {
            try {
                var said = ""
                withTimeoutOrNull(WakeListening3Phrases.TEACH_WINDOW_MS) { said = dictation.listen(language, onPartial = { said = it }) }
                dictation.finish()
                val now = settings.wakeListening3.wakeLearned
                when (val taught = WakeListening3Phrases.teach(said, WakePhrases.parse(settings.wakePhrases), now)) {
                    WakeTaught.Nothing -> problem = nothing
                    is WakeTaught.Already -> results += already.replace("%1\$s", taught.heard)
                    is WakeTaught.Learned -> {
                        results += added.replace("%1\$s", taught.heard)
                        // Read again from the settings as they are now: another listen may have added one meanwhile.
                        onUpdate { app ->
                            val again = WakeListening3Phrases.teach(said, WakePhrases.parse(app.wakePhrases), app.wakeListening3.wakeLearned)
                            if (again is WakeTaught.Learned) app.copy(wakeListening3 = app.wakeListening3.copy(wakeLearned = again.learned)) else app
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message
            } finally {
                listening = false
            }
        }
    }
    BottomSheet(visible = true, onDismiss = {
        dictation.finish()
        onDismiss()
    }) {
        Column(
            Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Res.string.wl3_teach_title), style = Theme[typography][title], color = Theme[colors][text])
            Text(stringResource(Res.string.wl3_teach_sheet_detail, phrase), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            results.forEach { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][textSecondary]) }
            when {
                listening -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spinner()
                    Text(stringResource(Res.string.wl3_teach_say, phrase), style = Theme[typography][body], color = Theme[colors][text])
                }
                results.size < WakeListening3Phrases.TEACH_TIMES -> Button(
                    stringResource(Res.string.wl3_teach_listen, results.size + 1, WakeListening3Phrases.TEACH_TIMES),
                    onClick = { microphone.withMicrophone(onDenied = { problem = micNeeded }) { listenOnce() } },
                    modifier = Modifier.fillMaxWidth(),
                )
                else -> Button(stringResource(Res.string.app_done), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
            problem?.let { Text(it, style = Theme[typography][bodySmall], color = Theme[colors][warning]) }
        }
    }
}
