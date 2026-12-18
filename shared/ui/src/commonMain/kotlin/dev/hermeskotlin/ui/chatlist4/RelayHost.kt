package dev.hermeskotlin.ui.chatlist4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.chatlist4.BotRelay
import org.koin.mp.KoinPlatform

/** The app's bot relay; null where Koin isn't up (previews, settings tests). */
internal fun botRelayOrNull(): BotRelay? = runCatching { KoinPlatform.getKoinOrNull()?.getOrNull<BotRelay>() }.getOrNull()

/**
 * Runs the relay between bots on different gateways while it is switched on ([on]) and the app is open ([open]);
 * stops it when either goes, and when the signed-in screen leaves (a sign-out). Draws nothing.
 */
@Composable
fun ChatList4RelayHost(on: Boolean, open: Boolean) {
    val relay = remember { botRelayOrNull() } ?: return
    LaunchedEffect(relay, on, open) { relay.setWanted(on, open) }
    DisposableEffect(relay) { onDispose { relay.setWanted(on = false, open = false) } }
}
