package dev.hermeskotlin.ui.look4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.hermeskotlin.core.appearance3.Appearance3AgentPulse
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.look4.look4ScheduleStep
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.components.localMoment
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
internal fun Look4Schedule(settings: AppSettings, store: SettingsStore) {
    if (!settings.look4.schedule || settings.eInk4.enabled) return
    val koin = KoinPlatform.getKoinOrNull()
    val pulse = remember(koin) { koin?.getOrNull<Appearance3AgentPulse>()?.pulse }
    val host = remember(koin) { koin?.getOrNull<ChatHost>() }
    val chats = remember(host) { host?.session?.flatMapLatest { it?.state ?: flowOf(null) } }
    val remote = pulse?.collectAsStateWithLifecycle()?.value
    val current = chats?.collectAsStateWithLifecycle(initialValue = null)?.value
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, lifecycle, settings.look4, settings.appearance3.savedThemes, remote?.busy, current?.running) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                val epochMillis = Clock.System.now().toEpochMilliseconds()
                val moment = localMoment(epochMillis)
                val minute = moment.hour * 60 + moment.minute
                val loaded = store.settings.value
                fun busy() = pulse?.value?.busy == true || host?.session?.value?.state?.value?.running == true
                if (loaded != null && look4ScheduleStep(loaded, minute, moment.epochDay, busy()) != null) {
                    store.update { look4ScheduleStep(it, minute, moment.epochDay, busy()) ?: it }
                }
                delay(minOf(15_000, 60_000 - epochMillis.mod(60_000L)))
            }
        }
    }
}
