package dev.hermeskotlin.ui.skilltools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.hermeskotlin.core.capabilities.HubSkill
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.designsystem.*
import dev.hermeskotlin.designsystem.components.*
import dev.hermeskotlin.ui.admin.*
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.stringResource

/** Which of the hub page's extra sheets is open. */
class HubExtrasState {
    var updates by mutableStateOf(false)
    var import by mutableStateOf(false)
}

@Composable
fun rememberHubExtras(): HubExtrasState = remember { HubExtrasState() }

/** The hub header's buttons: Updates (checked before anything is updated) and From link. */
@Composable
fun HubExtrasActions(extras: HubExtrasState) {
    Button(stringResource(Res.string.st3_updates_open), onClick = { extras.updates = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
    Button(stringResource(Res.string.st3_import_open), onClick = { extras.import = true }, variant = ButtonVariant.Ghost, size = ButtonSize.Small)
}

/**
 * The hub page's sheets: the update check with Update all, and installing from a link or zip. [openInHub] shows a
 * linked skill on the hub's own page (preview, scan findings, then Install).
 */
@Composable
fun HubExtrasSheets(extras: HubExtrasState, gateway: SavedGateway, profile: String?, openInHub: (HubSkill) -> Unit, onSkillsChanged: () -> Unit) {
    if (extras.updates) HubUpdatesSheet(gateway, profile, onDismiss = { extras.updates = false }, onUpdated = onSkillsChanged)
    if (extras.import) SkillImportSheet(gateway, profile, onDismiss = { extras.import = false }, openInHub = { skill ->
        extras.import = false
        openInHub(skill)
    }, onInstalled = onSkillsChanged)
}
