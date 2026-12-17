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
import dev.hermeskotlin.core.settings.mutedChatKey
import dev.hermeskotlin.core.notify3.Notify3MuteFor
import dev.hermeskotlin.core.notify3.notify3MuteEnds
import dev.hermeskotlin.core.notify3.timedMuteEnds
import dev.hermeskotlin.core.notify3.withChatMutedUntil
import dev.hermeskotlin.core.notify3.withChatUnmuted
import dev.hermeskotlin.ui.components.localMoment
import dev.hermeskotlin.ui.components.messageTime
import dev.hermeskotlin.ui.components.uses24HourClock
import kotlin.time.Clock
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
 * chat keeps alerting, and approvals and questions it waits on still come through. Mute asks for how long first (an
 * hour, until tomorrow morning, until unmuted: Notify3Prefs.kt); a timed mute ends by itself.
 */
@Composable
internal fun ChatMuteSheetAction(storedSessionId: String, onDismiss: () -> Unit) {
    val store = rememberKoinOrNull<SettingsStore>() ?: return
    val prefs by store.settings.collectAsState()
    val where = rememberMuteScope() ?: return
    val settings = prefs ?: return
    val now = Clock.System.now().toEpochMilliseconds()
    val until = settings.timedMuteEnds(mutedChatKey(where.first, where.second, storedSessionId), now)
    val muted = settings.isChatMuted(where.first, where.second, storedSessionId) || until != null
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    if (muted) {
        SheetAction(
            if (until != null) {
                stringResource(Res.string.notify3_unmute_until, messageTime(until / 1000.0, uses24HourClock()))
            } else {
                stringResource(Res.string.sessions_unmute_notifications)
            },
            Lucide.Bell,
            {
                onDismiss()
                scope.launch { store.update { it.withChatUnmuted(where.first, where.second, storedSessionId) } }
            },
        )
        return
    }
    if (!choosing) {
        // Stays open: the next tap picks how long.
        SheetAction(stringResource(Res.string.sessions_mute_notifications), Lucide.BellOff, { choosing = true })
        return
    }
    fun mute(length: Notify3MuteFor) {
        onDismiss()
        val at = Clock.System.now().toEpochMilliseconds()
        val moment = localMoment(at)
        val ends = notify3MuteEnds(length, at, moment.hour * 60 + moment.minute)
        scope.launch { store.update { it.withChatMutedUntil(where.first, where.second, storedSessionId, ends, at) } }
    }
    SheetAction(stringResource(Res.string.notify3_mute_hour), Lucide.BellOff, { mute(Notify3MuteFor.Hour) })
    SheetAction(stringResource(Res.string.notify3_mute_morning), Lucide.BellOff, { mute(Notify3MuteFor.UntilMorning) })
    SheetAction(stringResource(Res.string.notify3_mute_always), Lucide.BellOff, { mute(Notify3MuteFor.Always) })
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
