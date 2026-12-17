package dev.hermeskotlin.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composeunstyled.Text
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.theme.Theme
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.deviceSpeechTuning
import dev.hermeskotlin.core.voice.AndroidDeviceSpeechSetup
import dev.hermeskotlin.core.voice.DeviceSpeechEngines
import dev.hermeskotlin.core.voice.DeviceSpeechTuning
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.SegmentedControl
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

@Composable
internal actual fun ColumnScope.VoiceOutputPlatformSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    // Permissions granted in the system's screens show once Settings is back.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    if (settings.voiceDeviceSpeech) DeviceVoiceRows(context, settings, onUpdate)
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_bubble),
        detail = stringResource(Res.string.port2_vo_bubble_detail),
        checked = settings.voiceChatBubble,
        onCheckedChange = { on -> onUpdate { it.copy(voiceChatBubble = on) } },
    )
    val overlays = remember(resumed, settings.voiceChatBubble) { Settings.canDrawOverlays(context) }
    if (settings.voiceChatBubble && !overlays) {
        ActionRow(stringResource(Res.string.port2_vo_bubble_permission), Lucide.Layers) {
            open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_notif),
        detail = stringResource(Res.string.port2_vo_notif_detail),
        checked = settings.readNotificationsAloud,
        onCheckedChange = { on -> onUpdate { it.copy(readNotificationsAloud = on) } },
    )
    if (settings.readNotificationsAloud) NoticeRows(context, settings, onUpdate, resumed)
}

/** The phone's own voice: its engine (and whether the device's default turns this app away), rate, pitch, a sample. */
@Composable
private fun DeviceVoiceRows(context: Context, settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val setup = remember(context) { AndroidDeviceSpeechSetup(context.applicationContext) }
    val engines by produceState(DeviceSpeechEngines(), setup) {
        value = withContext(Dispatchers.IO) { runCatching { setup.engines() }.getOrDefault(DeviceSpeechEngines()) }
    }
    val title = stringResource(Res.string.port2_vo_tts_engine)
    val detail = stringResource(Res.string.port2_vo_tts_engine_detail)
    if (!settingShown(title, detail)) return
    Divider()
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        Text(detail, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
        val picked = settings.deviceSpeechEngine
        EngineChoice(stringResource(Res.string.port2_vo_tts_default), picked.isEmpty()) { onUpdate { it.copy(deviceSpeechEngine = "") } }
        engines.engines.forEach { engine ->
            EngineChoice(engine.label, picked == engine.id) { onUpdate { it.copy(deviceSpeechEngine = engine.id) } }
        }
        if (engines.withheldDefault.isNotEmpty()) {
            Text(
                if (engines.standIn.isNotEmpty()) stringResource(Res.string.port2_vo_tts_withheld, engines.withheldDefault, engines.standIn)
                else stringResource(Res.string.port2_vo_tts_withheld_other, engines.withheldDefault),
                style = Theme[typography][bodySmall],
                color = Theme[colors][warning],
            )
        }
    }
    Divider()
    StepField(stringResource(Res.string.port2_vo_tts_rate), settings.deviceSpeechRate) { step -> onUpdate { it.copy(deviceSpeechRate = step) } }
    Divider()
    StepField(stringResource(Res.string.port2_vo_tts_pitch), settings.deviceSpeechPitch) { step -> onUpdate { it.copy(deviceSpeechPitch = step) } }
    Divider()
    val sampleText = stringResource(Res.string.port2_vo_tts_sample_text)
    val scope = rememberCoroutineScope()
    var sampling by remember { mutableStateOf<Job?>(null) }
    ActionRow(stringResource(Res.string.port2_vo_tts_sample), Lucide.Play) {
        sampling?.cancel()
        val tuning: DeviceSpeechTuning = settings.deviceSpeechTuning
        sampling = scope.launch { runCatching { setup.sample(sampleText, tuning) } }
    }
    Divider()
    ActionRow(stringResource(Res.string.port2_vo_tts_install), Lucide.Download) {
        setup.installVoiceData(settings.deviceSpeechEngine.takeIf { it.isNotBlank() })
    }
}

@Composable
private fun EngineChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, style = Theme[typography][body], color = Theme[colors][text], modifier = Modifier.weight(1f))
        if (selected) UnstyledIcon(Lucide.Check, contentDescription = null, tint = Theme[colors][accentText], modifier = Modifier.size(18.dp))
    }
}

/** A rate or pitch: one of [DeviceSpeechTuning.STEPS]. */
@Composable
private fun StepField(title: String, value: Float, onSelect: (Float) -> Unit) {
    if (!settingShown(title)) return
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = Theme[typography][body], color = Theme[colors][text])
        val steps = DeviceSpeechTuning.STEPS
        val labels = steps.associateWith { speechStepLabel(it) }
        SegmentedControl(
            options = steps,
            selected = steps.minByOrNull { kotlin.math.abs(it - value) } ?: 1f,
            onSelect = onSelect,
            optionLabel = { labels.getValue(it) },
        )
    }
}

/** Notifications read aloud: the access it needs, the apps, and when. */
@Composable
private fun NoticeRows(context: Context, settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, resumed: Int) {
    val access = remember(resumed) { context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context) }
    if (!access) {
        ActionRow(stringResource(Res.string.port2_vo_notif_access), Lucide.Bell) {
            open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }
    Divider()
    var picking by remember { mutableStateOf(false) }
    val appsTitle = stringResource(Res.string.port2_vo_notif_apps)
    val count = stringResource(Res.string.port2_vo_notif_apps_count, settings.readNotificationsApps.size)
    if (settingShown(appsTitle)) {
        Row(
            Modifier.fillMaxWidth().clickable { picking = !picking }.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(Lucide.AudioLines)
            Column(Modifier.weight(1f)) {
                Text(appsTitle, style = Theme[typography][body], color = Theme[colors][text])
                Text(count, style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            }
            UnstyledIcon(if (picking) Lucide.ChevronUp else Lucide.ChevronDown, contentDescription = null, tint = Theme[colors][textTertiary], modifier = Modifier.size(16.dp))
        }
    }
    if (picking) {
        val apps by produceState(emptyList<Pair<String, String>>(), context) { value = withContext(Dispatchers.IO) { launcherApps(context) } }
        val chosen = settings.readNotificationsApps.toSet()
        // The ones picked first, then the rest by name.
        apps.sortedBy { (id, _) -> id !in chosen }.forEach { (id, label) ->
            SwitchRow(
                title = label,
                detail = null,
                checked = id in chosen,
                onCheckedChange = { on ->
                    onUpdate { s -> s.copy(readNotificationsApps = if (on) (s.readNotificationsApps + id).distinct() else s.readNotificationsApps - id) }
                },
            )
        }
    }
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_notif_screen_off),
        detail = null,
        checked = settings.readNotificationsScreenOff,
        onCheckedChange = { on -> onUpdate { it.copy(readNotificationsScreenOff = on) } },
    )
    Divider()
    SwitchRow(
        title = stringResource(Res.string.port2_vo_notif_headphones),
        detail = null,
        checked = settings.readNotificationsHeadphones,
        onCheckedChange = { on -> onUpdate { it.copy(readNotificationsHeadphones = on) } },
    )
    Divider()
    val quietTitle = stringResource(Res.string.port2_vo_notif_quiet)
    if (settingShown(quietTitle)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(quietTitle, style = Theme[typography][body], color = Theme[colors][text])
            Text(stringResource(Res.string.port2_vo_notif_quiet_detail), style = Theme[typography][bodySmall], color = Theme[colors][textTertiary])
            val off = stringResource(Res.string.port2_vo_notif_quiet_off)
            val labels = NOTICE_QUIET_HOURS.associateWith { (s, e) -> if (s == e) off else quietHoursLabel(s, e) }
            val now = settings.readNotificationsQuietStart to settings.readNotificationsQuietEnd
            SegmentedControl(
                options = NOTICE_QUIET_HOURS,
                selected = NOTICE_QUIET_HOURS.firstOrNull { it == now || it.first == it.second && now.first == now.second } ?: now,
                onSelect = { (s, e) -> onUpdate { it.copy(readNotificationsQuietStart = s, readNotificationsQuietEnd = e) } },
                optionLabel = { labels[it] ?: quietHoursLabel(it.first, it.second) },
            )
        }
    }
}

/** The apps a person can open, by package and name, sorted by name; this app left out. */
private fun launcherApps(context: Context): List<Pair<String, String>> = runCatching {
    val packages = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    packages.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
        .map { it.activityInfo.packageName to it.loadLabel(packages).toString() }
        .filter { (id, _) -> id != context.packageName }
        .distinctBy { it.first }
        .sortedBy { it.second.lowercase() }
}.getOrDefault(emptyList())

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
