package dev.hermeskotlin.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.Clock
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.ui.isDesktop
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Settings › Voice: simple commands said to the voice chat or the assistant panel ("set a timer for 5 minutes",
 * "flashlight on") run on the phone at once. Android only. Called from the Voice section with one line.
 */
@Composable
internal fun ColumnScope.InstantCommandsSettings(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    if (isDesktop) return
    Divider()
    SwitchRow(
        title = stringResource(Res.string.pt2_instant_title),
        detail = stringResource(Res.string.pt2_instant_detail),
        checked = settings.instantCommands,
        onCheckedChange = { on -> onUpdate { it.copy(instantCommands = on) } },
        icon = Lucide.Zap,
    )
}

/**
 * Settings › Phone tools: the phone's context (time zone, battery, network, and roughly where it is if allowed) with
 * each message, for the model only. Needs the gateway's plugin, as the phone tools do.
 */
@Composable
internal fun PhoneContextSection(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    Section(stringResource(Res.string.pt2_context_section)) {
        SwitchRow(
            title = stringResource(Res.string.pt2_context_title),
            detail = stringResource(Res.string.pt2_context_detail),
            checked = settings.phoneContext,
            onCheckedChange = { on -> onUpdate { it.copy(phoneContext = on) } },
            icon = Lucide.Clock,
        )
        if (settings.phoneContext) {
            Divider()
            SwitchRow(
                title = stringResource(Res.string.pt2_context_location_title),
                detail = stringResource(Res.string.pt2_context_location_detail),
                checked = settings.phoneContextLocation,
                onCheckedChange = { on -> onUpdate { it.copy(phoneContextLocation = on) } },
                icon = Lucide.MapPin,
            )
        }
    }
}
