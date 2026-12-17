package dev.hermeskotlin.ui.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.Lucide
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.settings.isChatMuted
import dev.hermeskotlin.core.settings.mutedProjectKey
import dev.hermeskotlin.core.settings.withChatMuted
import dev.hermeskotlin.core.settings.withProjectMuted
import dev.hermeskotlin.designsystem.components.SheetAction
import dev.hermeskotlin.ui.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/** The gateway in use and the profile its chat list shows, for the keys a mute is kept under. */
@Composable
private fun rememberMuteScope(): Pair<String, String?>? {
    val gateways = rememberKoinOrNull<GatewayRepository>() ?: return null
    val profiles = rememberKoinOrNull<ProfileStore>() ?: return null
    var scope by remember { mutableStateOf<Pair<String, String?>?>(null) }
    LaunchedEffect(Unit) {
        val gateway = gateways.current() ?: return@LaunchedEffect
        scope = gateway.url to profiles.get(gateway.gatewayUrl)
    }
    return scope
}

/**
 * Mute or unmute one chat's notifications, in its actions sheet: its finished replies stop alerting, every other
 * chat keeps alerting, and approvals and questions it waits on still come through.
 */
@Composable
internal fun ChatMuteSheetAction(storedSessionId: String, onDismiss: () -> Unit) {
    val store = rememberKoinOrNull<SettingsStore>() ?: return
    val prefs by store.settings.collectAsState()
    val where = rememberMuteScope() ?: return
    val settings = prefs ?: return
    val muted = settings.isChatMuted(where.first, where.second, storedSessionId)
    val scope = rememberCoroutineScope()
    SheetAction(
        stringResource(if (muted) Res.string.sessions_unmute_notifications else Res.string.sessions_mute_notifications),
        if (muted) Lucide.Bell else Lucide.BellOff,
        {
            onDismiss()
            scope.launch { store.update { it.withChatMuted(where.first, where.second, storedSessionId, !muted) } }
        },
    )
}

/** Mute or unmute every chat in a project, in the project's actions sheet. */
@Composable
internal fun ProjectMuteSheetAction(projectId: String, onDismiss: () -> Unit) {
    val store = rememberKoinOrNull<SettingsStore>() ?: return
    val prefs by store.settings.collectAsState()
    val where = rememberMuteScope() ?: return
    val settings = prefs ?: return
    val muted = mutedProjectKey(where.first, where.second, projectId) in settings.mutedProjects
    val scope = rememberCoroutineScope()
    SheetAction(
        stringResource(if (muted) Res.string.sessions_unmute_project else Res.string.sessions_mute_project),
        if (muted) Lucide.Bell else Lucide.BellOff,
        {
            onDismiss()
            scope.launch { store.update { it.withProjectMuted(where.first, where.second, projectId, !muted) } }
        },
    )
}

/** [T] from the app's Koin graph; null where there's none (a preview, a sheet drawn in a test): the action is left out. */
@Composable
private inline fun <reified T : Any> rememberKoinOrNull(): T? =
    remember { runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<T>() }.getOrNull() }
