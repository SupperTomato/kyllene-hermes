package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Radio
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.designsystem.components.Button
import dev.hermeskotlin.designsystem.components.ButtonSize
import dev.hermeskotlin.designsystem.components.ButtonVariant
import dev.hermeskotlin.designsystem.components.Dialog
import dev.hermeskotlin.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** A UnifiedPush distributor app installed on this device: its package and its name. */
data class PushDistributorChoice(val packageName: String, val label: String)

/** The UnifiedPush distributors installed here; none where there are none (the desktop). */
@Composable
internal expect fun rememberPushDistributors(): List<PushDistributorChoice>

/**
 * Which app holds the Notifications anywhere connection: Kyllene's own ntfy stream, or a UnifiedPush distributor
 * installed on the phone (the ntfy app, say), which keeps one connection for every app. Shown only where one is
 * installed, or one was picked before.
 */
@Composable
internal fun PushDistributorRow(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val installed = rememberPushDistributors()
    if (installed.isEmpty() && settings.pushDistributor.isBlank()) return
    var open by remember { mutableStateOf(false) }
    val own = stringResource(Res.string.settings_push_distributor_own)
    val current = installed.firstOrNull { it.packageName == settings.pushDistributor }?.label
        ?: settings.pushDistributor.takeIf { it.isNotBlank() }
        ?: own
    Divider()
    NavRow(
        title = stringResource(Res.string.settings_push_distributor),
        detail = current,
        icon = Lucide.Radio,
        onClick = { open = true },
    )
    Dialog(
        visible = open,
        onDismissRequest = { open = false },
        title = stringResource(Res.string.settings_push_distributor),
        message = stringResource(Res.string.settings_push_distributor_detail),
        actions = {
            Button(stringResource(Res.string.common_cancel), onClick = { open = false }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
        },
    ) {
        val pick = { packageName: String ->
            open = false
            onUpdate { it.copy(pushDistributor = packageName) }
        }
        Button(own, onClick = { pick("") }, variant = if (settings.pushDistributor.isBlank()) ButtonVariant.Primary else ButtonVariant.Ghost, size = ButtonSize.Small)
        installed.forEach { choice ->
            Button(
                choice.label,
                onClick = { pick(choice.packageName) },
                variant = if (choice.packageName == settings.pushDistributor) ButtonVariant.Primary else ButtonVariant.Ghost,
                size = ButtonSize.Small,
            )
        }
    }
}
