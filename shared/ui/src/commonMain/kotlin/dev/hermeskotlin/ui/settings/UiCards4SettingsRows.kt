package dev.hermeskotlin.ui.settings

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.uicards4.UiCardsSkillApi
import dev.hermeskotlin.core.uicards4.UiCardsSkillState
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

@Composable
internal fun UiCards4SettingsRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit, gateway: SavedGateway?) {
    Divider()
    SwitchRow(
        title = stringResource(Res.string.uicards4_title),
        detail = stringResource(Res.string.uicards4_detail),
        checked = settings.uiCards4.uiFences,
        onCheckedChange = { on -> onUpdate { it.copy(uiCards4 = it.uiCards4.copy(uiFences = on)) } },
        icon = Lucide.SquareStack,
    )
    if (gateway != null && settings.uiCards4.uiFences) key(gateway.url) { UiCards4SkillRows(gateway) }
}

@Composable
private fun UiCards4SkillRows(gateway: SavedGateway) {
    val api = remember { KoinPlatform.getKoinOrNull()?.getOrNull<UiCardsSkillApi>() } ?: return
    val profiles = remember { KoinPlatform.getKoinOrNull()?.getOrNull<ProfileStore>() }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<UiCardsSkillState?>(null) }
    var busy by remember { mutableStateOf(false) }
    val action = when (status) {
        UiCardsSkillState.Installed -> Res.string.uicards4_skill_disable
        UiCardsSkillState.Disabled -> Res.string.uicards4_skill_enable
        else -> Res.string.uicards4_skill_install
    }
    if (busy) {
        ActionRow(stringResource(Res.string.uicards4_skill_working), Lucide.Download) {}
    } else {
        ActionRow(stringResource(action), Lucide.Download) {
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        val profile = profiles?.get(gateway.gatewayUrl)
                        status = when (val current = api.state(gateway.gatewayUrl, profile)) {
                            UiCardsSkillState.Installed -> if (status == current) api.setEnabled(gateway.gatewayUrl, profile, false) else current
                            UiCardsSkillState.Disabled -> if (status == current) api.setEnabled(gateway.gatewayUrl, profile, true) else current
                            UiCardsSkillState.Missing -> api.install(gateway.gatewayUrl, profile)
                            is UiCardsSkillState.Failed -> current
                        }
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }
    if (status is UiCardsSkillState.Failed) {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            com.composeunstyled.Text(stringResource(Res.string.uicards4_skill_failed))
        }
    }
}
