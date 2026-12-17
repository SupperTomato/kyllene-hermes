package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Wear3Settings
import dev.hermeskotlin.ui.resources.*
import dev.hermeskotlin.ui.voice.Wear3FrameSource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * Settings › Connected devices › Camera in voice mode (wear3, R3-34-11 and R3-20-10): a photo goes with what's said
 * when the words ask for one, and with New scenes, whenever the view has changed. Off; asks for the camera when turned
 * on. Shown only where there's a camera to take frames from (the phone).
 */
@Composable
internal fun Wear3VisionSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val source = remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<Wear3FrameSource>() }.getOrNull() }
    if (source == null) return
    val permissions = rememberWear3Permissions()
    val s = settings.wear3
    fun set(change: (Wear3Settings) -> Wear3Settings) = onUpdate { it.copy(wear3 = change(it.wear3)) }
    var refused by remember { mutableStateOf(false) }
    Section(stringResource(Res.string.wear3_vision_section)) {
        SwitchRow(
            title = stringResource(Res.string.wear3_vision_asked),
            detail = stringResource(Res.string.wear3_vision_asked_detail),
            checked = s.visionWhenAsked,
            onCheckedChange = { on ->
                if (!on) {
                    set { it.copy(visionWhenAsked = false) }
                } else {
                    permissions.ask(Wear3Permission.Camera) { granted ->
                        refused = !granted
                        if (granted) set { it.copy(visionWhenAsked = true) }
                    }
                }
            },
            icon = Lucide.Camera,
        )
        if (refused) Wear3Note(stringResource(Res.string.wear3_vision_refused))
        if (s.visionWhenAsked) {
            Divider()
            SwitchRow(
                title = stringResource(Res.string.wear3_vision_scenes),
                detail = stringResource(Res.string.wear3_vision_scenes_detail),
                checked = s.visionNewScenes,
                onCheckedChange = { on -> set { it.copy(visionNewScenes = on) } },
                icon = Lucide.Eye,
            )
        }
        Wear3Note(stringResource(Res.string.wear3_vision_glasses))
    }
}
